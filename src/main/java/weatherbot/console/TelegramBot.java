package weatherbot.console;


import org.telegram.telegrambots.client.okhttp.OkHttpTelegramClient;
import org.telegram.telegrambots.longpolling.util.LongPollingSingleThreadUpdateConsumer;
import org.telegram.telegrambots.meta.api.methods.send.SendMessage;
import org.telegram.telegrambots.meta.api.objects.Update;
import org.telegram.telegrambots.meta.exceptions.TelegramApiException;
import org.telegram.telegrambots.meta.generics.TelegramClient;
import weatherbot.bot.WeatherBot;
import weatherbot.model.User;
import weatherbot.service.WeatherService;
import weatherbot.storage.UserBank;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import static java.awt.SystemColor.text;

public class TelegramBot implements LongPollingSingleThreadUpdateConsumer {
    private final UserBank userBank;
    private final WeatherService weatherService;
    private final TelegramClient telegramClient;


    private final Map<Long, WeatherBot> sessions = new ConcurrentHashMap<>();

    public TelegramBot(UserBank userBank, String botToken, WeatherService weatherService) {
        this.userBank = userBank;
        this.telegramClient = new OkHttpTelegramClient(botToken);
        this.weatherService = weatherService;
    }

    @Override
    public void consume(Update update) {
        if (!update.hasMessage() || !update.getMessage().hasText()) {
            return;
        }

        long chatId = update.getMessage().getChatId();
        String incomingText = update.getMessage().getText().trim();

        if (text.equals("/start") || !sessions.containsKey(chatId)) {
            WeatherBot userBot = new WeatherBot(userBank, weatherService);
            sessions.put(chatId, userBot);
            sendText(chatId, userBot.start());
        }

            WeatherBot userBot = sessions.get(chatId);
            String reply = userBot.reply(incomingText);
            sendText(chatId, reply);

            if (userBot.isFinished()) {
                sessions.remove(chatId);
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