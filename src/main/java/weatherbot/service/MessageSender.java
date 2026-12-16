package weatherbot.service;

/**
 * Отправляет сообщение в чат. Нужен планировщику рассылки, чтобы он не зависел от Telegram:
 * в боте это отправка через Telegram, в тестах — лямбда, которая запоминает сообщения.
 */
@FunctionalInterface
public interface MessageSender {
    void send(long chatId, String text);
}
