package weatherbot.service;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WeatherServiceTest {
    private final WeatherClient fakeClient = city -> switch (city) {
        case "пермь" -> "сегодня дождь, целый день идет дождь, +5°C.";
        case "москва" -> "сегодня облачно, возможен небольшой дождь, +15°C.";
        case "екатеринбург" -> "прохладно, переменная облачность, +10°C.";
        case "челябинск" -> "ясно, без осадков, +12°C.";
        case "санкт-петербург" -> "как всегда: ветер, дожди, берите зонт, +13°C.";
        default -> null;
    };

    private final WeatherService service = new WeatherService(fakeClient);

    @Test
    @DisplayName("Для известного города возвращается его прогноз")
    void knownCityReturnsForecast() {
        assertEquals("В Перми сегодня дождь, целый день идет дождь, +5°C.",
                service.getForecast("пермь"));
    }

    @Test
    @DisplayName("Регистр букв в названии города не важен")
    void cityCaseIsIgnored() {
        String expected = service.getForecast("москва");
        assertEquals(expected, service.getForecast("МОСКВА"));
        assertEquals(expected, service.getForecast("Москва"));
    }

    @Test
    @DisplayName("Пробелы по краям названия города не важны")
    void citySpacesAreIgnored() {
        assertEquals(service.getForecast("екатеринбург"), service.getForecast("  Екатеринбург  "));
    }

    @Test
    @DisplayName("Города с дефисом распознаются и склоняются")
    void hyphenatedCitiesAreRecognized() {
        assertEquals("В Санкт-Петербурге как всегда: ветер, дожди, берите зонт, +13°C.",
                service.getForecast("Санкт-Петербург"));
    }

    @Test
    @DisplayName("Название города склоняется в предложный падеж")
    void cityNameIsDeclined() {
        assertTrue(service.getForecast("челябинск").contains("Челябинске"));
        assertTrue(service.getForecast("екатеринбург").contains("Екатеринбурге"));
        assertTrue(service.getForecast("москва").contains("Москве"));
        assertTrue(service.getForecast("пермь").contains("Перми"));
    }

    @Test
    @DisplayName("Склонение: -о, -е, -и, -у, -ю не меняются; -ий меняется на -ем; -ь на -и")
    void declensionRules() {
        WeatherService echo = new WeatherService(city -> "ясно.");
        assertEquals("В Токио ясно.", echo.getForecast("токио"));
        assertEquals("В Сочи ясно.", echo.getForecast("сочи"));
        assertEquals("В Нижнем ясно.", echo.getForecast("нижний"));
        assertEquals("В Казани ясно.", echo.getForecast("казань"));
    }

    @Test
    @DisplayName("Для неизвестного города возвращается сообщение об ошибке с его названием")
    void unknownCityReturnsErrorMessage() {
        assertEquals("Не удалось получить прогноз для города Омск. Проверь название или попробуй позже.",
                service.getForecast("Омск"));
    }

    @Test
    @DisplayName("Если клиент вернул null, выдаётся сообщение об ошибке")
    void clientReturnsNull() {
        WeatherService nullService = new WeatherService(city -> null);
        assertTrue(nullService.getForecast("Пермь").startsWith("Не удалось получить прогноз для города Пермь"));
    }

    @Test
    @DisplayName("Пустое название города не уходит в клиент")
    void emptyCityIsRejected() {
        WeatherService failingService = new WeatherService(city -> {
            throw new AssertionError("Клиент не должен вызываться для пустого города");
        });
        assertEquals("Название города не может быть пустым.", failingService.getForecast("   "));
    }

    @Test
    @DisplayName("Клиент получает название города в нижнем регистре и без пробелов")
    void clientReceivesNormalizedCity() {
        WeatherService checkingService = new WeatherService(city -> {
            assertEquals("пермь", city);
            return "ясно, +1°C.";
        });
        assertEquals("В Перми ясно, +1°C.", checkingService.getForecast("  ПЕРМЬ "));
    }
}
