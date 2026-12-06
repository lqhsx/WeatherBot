package weatherbot.model;

/**
 * Пользователь бота. Неизменяемый объект: данные задаются один раз при создании.
 * chatId — идентификатор чата в Telegram, 0 для консольного пользователя.
 */
public class User {
    private final long id;
    private final String name;
    private final String city;
    private final long chatId;

    public User(long id, String name, String city) {
        this(id, name, city, 0);
    }

    public User(long id, String name, String city, long chatId) {
        this.id = id;
        this.name = name;
        this.city = city;
        this.chatId = chatId;
    }

    public long getId() {
        return id;
    }

    public String getName() {
        return name;
    }

    public String getCity() {
        return city;
    }

    public long getChatId() {
        return chatId;
    }
}
