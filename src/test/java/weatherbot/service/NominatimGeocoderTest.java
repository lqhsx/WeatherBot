package weatherbot.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.io.IOException;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class NominatimGeocoderTest {

    @Mock
    private HttpClient mockHttpClient;

    @Mock
    private HttpResponse<String> mockResponse;

    private NominatimGeocoder geocoder;
    private final ObjectMapper mapper = new ObjectMapper();

    @BeforeEach
    void setUp() {
        geocoder = new NominatimGeocoder(mockHttpClient);
    }

    @Test
    @DisplayName("Успешный поиск города: проверяем результат, User-Agent и формат координат")
    void findCity_Success_ReturnsCityAndSendsValidRequest() throws Exception {
        String jsonResponse = """
                {
                  "address": {
                    "city": "Москва",
                    "country": "Россия"
                  }
                }
                """;
        when(mockResponse.statusCode()).thenReturn(200);
        when(mockResponse.body()).thenReturn(jsonResponse);
        when(mockHttpClient.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class)))
                .thenReturn(mockResponse);

        String city = geocoder.findCity(55.755826, 37.617300);

        assertEquals("Москва", city);

        ArgumentCaptor<HttpRequest> requestCaptor = ArgumentCaptor.forClass(HttpRequest.class);
        verify(mockHttpClient, times(1)).send(requestCaptor.capture(), any());

        HttpRequest sentRequest = requestCaptor.getValue();
        assertEquals("GET", sentRequest.method());
        assertEquals("WeatherBotStudentProject/1.0", sentRequest.headers().firstValue("User-Agent").orElse(""));
        assertTrue(sentRequest.uri().toString().contains("lat=55.755826&lon=37.617300"));
    }

    @ParameterizedTest
    @DisplayName("Приоритет полей адреса: city > town > village > hamlet > municipality")
    @CsvSource({
            "'{\"address\":{\"city\":\"Казань\",\"town\":\"Посёлок\"}}', Казань",
            "'{\"address\":{\"town\":\"Суздаль\",\"village\":\"Село\"}}', Суздаль",
            "'{\"address\":{\"village\":\"Кукуево\",\"hamlet\":\"Хутор\"}}', Кукуево",
            "'{\"address\":{\"hamlet\":\"Дальний\",\"municipality\":\"Округ\"}}', Дальний",
            "'{\"address\":{\"municipality\":\"Район\"}}', Район"
    })
    void parseCity_RespectsFieldPriority(String json, String expected) throws Exception {
        JsonNode root = mapper.readTree(json);
        assertEquals(expected, geocoder.parseCity(root));
    }

    @Test
    @DisplayName("Пробелы и пустые значения в полях адреса пропускаются")
    void parseCity_SkipsBlankFields() throws Exception {
        String json = """
                {
                  "address": {
                    "city": "   ",
                    "town": "",
                    "village": "  Березовка  "
                  }
                }
                """;
        JsonNode root = mapper.readTree(json);
        assertEquals("Березовка", geocoder.parseCity(root));
    }

    @Test
    @DisplayName("Координаты в океане (нет блока address) -> возвращает null")
    void findCity_NoAddressInJson_ReturnsNull() throws Exception {
        when(mockResponse.statusCode()).thenReturn(200);
        when(mockResponse.body()).thenReturn("{\"error\":\"Unable to geocode\"}");
        when(mockHttpClient.send(any(), any(HttpResponse.BodyHandler.class))).thenReturn(mockResponse);

        assertNull(geocoder.findCity(0.0, 0.0));
        verify(mockHttpClient, times(1)).send(any(), any());
    }

    @Test
    @DisplayName("HTTP статус не 200 (например, 429 Too Many Requests) -> сразу null без повторов")
    void findCity_Non200Status_ReturnsNullWithoutRetry() throws Exception {
        when(mockResponse.statusCode()).thenReturn(429);
        when(mockHttpClient.send(any(), any(HttpResponse.BodyHandler.class))).thenReturn(mockResponse);

        assertNull(geocoder.findCity(55.0, 37.0));
        verify(mockHttpClient, times(1)).send(any(), any());
    }

    @Test
    @DisplayName("Сетевой сбой (IOException) -> повторяет запрос до 3 раз и возвращает город при успехе")
    void findCity_NetworkErrorThenSuccess_RetriesAndReturnsCity() throws Exception {
        when(mockResponse.statusCode()).thenReturn(200);
        when(mockResponse.body()).thenReturn("{\"address\":{\"town\":\"Тверь\"}}");

        when(mockHttpClient.send(any(), any(HttpResponse.BodyHandler.class)))
                .thenThrow(new IOException("Connection reset"))
                .thenThrow(new IOException("Read timed out"))
                .thenReturn(mockResponse);

        String result = geocoder.findCity(56.8587, 35.9176);

        assertEquals("Тверь", result);
        verify(mockHttpClient, times(3)).send(any(), any());
    }

    @Test
    @DisplayName("Все 3 попытки упали с IOException -> возвращает null")
    void findCity_AllRetriesFail_ReturnsNull() throws Exception {
        when(mockHttpClient.send(any(), any(HttpResponse.BodyHandler.class)))
                .thenThrow(new IOException("Network unreachable"));

        assertNull(geocoder.findCity(55.0, 37.0));
        verify(mockHttpClient, times(3)).send(any(), any());
    }

    @Test
    @DisplayName("Битый JSON в ответе -> возвращает null и не делает повторных запросов")
    void findCity_MalformedJson_ReturnsNullWithoutRetry() throws Exception {
        when(mockResponse.statusCode()).thenReturn(200);
        when(mockResponse.body()).thenReturn("{broken_json");
        when(mockHttpClient.send(any(), any(HttpResponse.BodyHandler.class))).thenReturn(mockResponse);

        assertNull(geocoder.findCity(55.0, 37.0));
        verify(mockHttpClient, times(1)).send(any(), any());
    }

    @Test
    @DisplayName("Прерывание потока (InterruptedException) -> восстанавливает флаг interrupt и возвращает null")
    void findCity_InterruptedException_RestoresInterruptFlagAndReturnsNull() throws Exception {
        when(mockHttpClient.send(any(), any(HttpResponse.BodyHandler.class)))
                .thenThrow(new InterruptedException("Thread interrupted"));

        assertNull(geocoder.findCity(55.0, 37.0));
        assertTrue(Thread.interrupted());
    }
}
