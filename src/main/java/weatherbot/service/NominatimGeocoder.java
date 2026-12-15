package weatherbot.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Locale;

/**
 * Определяет город по координатам через сервис Nominatim (OpenStreetMap).
 * Ключ API не нужен, но сервис требует, чтобы в запросе был заголовок User-Agent,
 * и просит не делать больше одного запроса в секунду (для учебного бота этого достаточно).
 */
public class NominatimGeocoder implements ReverseGeocoder {
    private static final String REVERSE_URL =
            "https://nominatim.openstreetmap.org/reverse?lat=%.6f&lon=%.6f"
                    + "&format=jsonv2&zoom=10&addressdetails=1&accept-language=ru";
    private static final String USER_AGENT = "WeatherBotStudentProject/1.0";

    /** Какие поля адреса считаем «городом», в порядке предпочтения. */
    private static final String[] PLACE_FIELDS = {"city", "town", "village", "hamlet", "municipality"};

    private static final int MAX_ATTEMPTS = 3;

    private final HttpClient httpClient;
    private final ObjectMapper objectMapper;

    public NominatimGeocoder() {
        this(HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(15))
                .build());
    }

    /** Конструктор для тестов: позволяет подставить свой HttpClient и не ходить в сеть. */
    NominatimGeocoder(HttpClient httpClient) {
        this.httpClient = httpClient;
        this.objectMapper = new ObjectMapper();
    }

    @Override
    public String findCity(double latitude, double longitude) {
        try {
            // Locale.US, чтобы в числах была точка, а не запятая
            String url = String.format(Locale.US, REVERSE_URL, latitude, longitude);
            return parseCity(sendGetRequest(url));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return null;
        } catch (Exception e) {
            System.err.println("Ошибка определения города по координатам: " + e);
            return null;
        }
    }

    /** GET-запрос с повтором при сетевых сбоях. Возвращает null, если статус не 200. */
    private JsonNode sendGetRequest(String url) throws Exception {
        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(url))
                .header("User-Agent", USER_AGENT)
                .timeout(Duration.ofSeconds(15))
                .GET()
                .build();

        IOException lastError = null;
        for (int attempt = 1; attempt <= MAX_ATTEMPTS; attempt++) {
            HttpResponse<String> response;
            try {
                response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
            } catch (IOException e) { // сеть: таймаут, обрыв соединения — пробуем ещё раз
                lastError = e;
                continue;
            }
            if (response.statusCode() != 200) {
                return null;
            }
            return objectMapper.readTree(response.body()); // битый JSON повторять бессмысленно
        }
        throw lastError;
    }

    /** Достаёт название населённого пункта из блока address ответа Nominatim. */
    String parseCity(JsonNode root) {
        if (root == null || !root.has("address")) {
            return null; // например {"error":"Unable to geocode"} — координаты в океане
        }
        JsonNode address = root.path("address");
        for (String field : PLACE_FIELDS) {
            String value = address.path(field).asText("").trim();
            if (!value.isEmpty()) {
                return value;
            }
        }
        return null;
    }
}
