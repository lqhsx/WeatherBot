package weatherbot.service;

/**
 * Определяет название города по координатам (обратное геокодирование).
 * Интерфейс с одним методом, поэтому в тестах его можно заменить лямбдой.
 */
public interface ReverseGeocoder {
    /**
     * @return название города, посёлка или деревни по-русски
     *         или null, если место не определилось или данные получить не удалось
     */
    String findCity(double latitude, double longitude);
}
