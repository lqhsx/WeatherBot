package weatherbot.service;

public interface WeatherClient {
    /**
     * @return описание текущей погоды (например, "ясно, +12°C (ощущается как +10°C), ветер 3 м/с, влажность 70%.")
     *         или null, если город не найден или данные получить не удалось
     */
    String fetchWeather(String normalizedCity);

    /**
     * @return описание погоды на завтра или null, если не удалось получить.
     *         По умолчанию не поддерживается (это позволяет по-прежнему писать клиент лямбдой).
     */
    default String fetchTomorrow(String normalizedCity) {
        return null;
    }
}
