package weatherbot.console;

import org.telegram.telegrambots.client.okhttp.OkHttpTelegramClient;
import org.telegram.telegrambots.longpolling.util.LongPollingSingleThreadUpdateConsumer;
import org.telegram.telegrambots.meta.api.methods.send.SendMessage;
import org.telegram.telegrambots.meta.api.objects.Update;
import org.telegram.telegrambots.meta.exceptions.TelegramApiException;
import org.telegram.telegrambots.meta.generics.TelegramClient;
import weatherbot.bot.WeatherBot;
import weatherbot.service.WeatherService;
import weatherbot.storage.UserBank;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Telegram-обёртка над WeatherBot. У каждого чата своя сессия (свой WeatherBot).
 * Сообщения обрабатываются в нескольких потоках: чат всегда попадает в один и тот же поток,
 * поэтому сообщения одного человека идут по порядку, а разные люди не ждут друг друга.
 */
public class TelegramBot implements LongPollingSingleThreadUpdateConsumer {
    private static final int WORKERS = 4;

    private final UserBank userBank;
    private final WeatherService weatherService;
    private final TelegramClient telegramClient;

    private final Map<Long, WeatherBot> sessions = new ConcurrentHashMap<>();
    private final ExecutorService[] workers = new ExecutorService[WORKERS];

    public TelegramBot(UserBank userBank, String botToken, WeatherService weatherService) {
        this.userBank = userBank;
        this.telegramClient = new OkHttpTelegramClient(botToken);
        this.weatherService = weatherService;
        for (int i = 0; i < WORKERS; i++) {
            workers[i] = Executors.newSingleThreadExecutor();
        }
    }

    @Override
    public void consume(Update update) {
        if (!update.hasMessage() || !update.getMessage().hasText()) {
            return;
        }
        long chatId = update.getMessage().getChatId();
        String text = update.getMessage().getText().trim();

        // сразу передаём работу потоку чата и освобождаем поток, который принимает сообщения
        workers[Math.floorMod(chatId, WORKERS)].submit(() -> handle(chatId, text));
    }

    private void handle(long chatId, String text) {
        try {
            WeatherBot bot = sessions.get(chatId);
            if (bot == null || text.equals("/start")) {
                bot = new WeatherBot(userBank, weatherService, chatId);
                sessions.put(chatId, bot);
                sendText(chatId, bot.start());
                return;
            }

            sendText(chatId, bot.reply(text));

            if (bot.isFinished()) {
                sessions.remove(chatId);
            }
        } catch (Exception e) {
            System.err.println("Ошибка обработки сообщения из чата " + chatId + ": " + e);
            sendText(chatId, "Что-то пошло не так. Попробуй ещё раз.");
        }
    }

    private void sendText(long chatId, String text) {
        SendMessage message = SendMessage.builder()
                .chatId(chatId)
                .text(text)
                .build();
        try {
            telegramClient.execute(message);
        } catch (TelegramApiException e) {
            System.err.println("Telegram API Error: " + e.getMessage());
        }
    }
}
