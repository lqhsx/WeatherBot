package weatherbot.console;

import org.telegram.telegrambots.client.okhttp.OkHttpTelegramClient;
import org.telegram.telegrambots.longpolling.util.LongPollingSingleThreadUpdateConsumer;
import org.telegram.telegrambots.meta.api.methods.send.SendMessage;
import org.telegram.telegrambots.meta.api.objects.Location;
import org.telegram.telegrambots.meta.api.objects.message.Message;
import org.telegram.telegrambots.meta.api.objects.Update;
import org.telegram.telegrambots.meta.api.objects.replykeyboard.ReplyKeyboardMarkup;
import org.telegram.telegrambots.meta.api.objects.replykeyboard.buttons.KeyboardButton;
import org.telegram.telegrambots.meta.api.objects.replykeyboard.buttons.KeyboardRow;
import org.telegram.telegrambots.meta.exceptions.TelegramApiException;
import org.telegram.telegrambots.meta.generics.TelegramClient;
import weatherbot.bot.BotState;
import weatherbot.bot.WeatherBot;
import weatherbot.service.DailyForecastScheduler;
import weatherbot.service.NominatimGeocoder;
import weatherbot.service.ReverseGeocoder;
import weatherbot.service.WeatherService;
import weatherbot.storage.SubscriptionBank;
import weatherbot.storage.UserBank;

import java.nio.file.Path;
import java.time.DateTimeException;
import java.time.ZoneId;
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
    private final ReverseGeocoder geocoder;
    private final SubscriptionBank subscriptions;
    private final DailyForecastScheduler scheduler;
    private final ReplyKeyboardMarkup locationKeyboard = createLocationKeyboard();
    private final ReplyKeyboardMarkup commandsKeyboard = createCommandsKeyboard();

    private final Map<Long, WeatherBot> sessions = new ConcurrentHashMap<>();
    private final ExecutorService[] workers = new ExecutorService[WORKERS];

    public TelegramBot(UserBank userBank, String botToken, WeatherService weatherService) {
        this(userBank, botToken, weatherService, new NominatimGeocoder());
    }

    public TelegramBot(UserBank userBank, String botToken, WeatherService weatherService,
                       ReverseGeocoder geocoder) {
        this(userBank, botToken, weatherService, geocoder,
                new SubscriptionBank(Path.of("subscriptions.txt")));
    }

    public TelegramBot(UserBank userBank, String botToken, WeatherService weatherService,
                       ReverseGeocoder geocoder, SubscriptionBank subscriptions) {
        this.userBank = userBank;
        this.telegramClient = new OkHttpTelegramClient(botToken);
        this.weatherService = weatherService;
        this.geocoder = geocoder;
        this.subscriptions = subscriptions;
        for (int i = 0; i < WORKERS; i++) {
            workers[i] = Executors.newSingleThreadExecutor();
        }

        // ежедневная рассылка: фоновый поток раз в 30 секунд проверяет, кому пора отправить погоду
        this.scheduler = new DailyForecastScheduler(subscriptions, userBank, weatherService, this::sendText);
        this.scheduler.start(subscriptionZone());
    }

    @Override
    public void consume(Update update) {
        if (!update.hasMessage()) {
            return;
        }
        Message message = update.getMessage();
        long chatId = message.getChatId();

        // сразу передаём работу потоку чата и освобождаем поток, который принимает сообщения
        if (message.hasLocation()) {
            Location location = message.getLocation();
            double latitude = location.getLatitude();
            double longitude = location.getLongitude();
            workers[Math.floorMod(chatId, WORKERS)]
                    .submit(() -> handleLocation(chatId, latitude, longitude));
        } else if (message.hasText()) {
            String text = message.getText().trim();
            workers[Math.floorMod(chatId, WORKERS)].submit(() -> handle(chatId, text));
        }
    }

    /** Геолокация: определяем город по координатам и сохраняем его в профиль. */
    private void handleLocation(long chatId, double latitude, double longitude) {
        try {
            WeatherBot bot = sessions.get(chatId);
            if (bot == null) {
                bot = new WeatherBot(userBank, weatherService, chatId, geocoder, subscriptions);
                sessions.put(chatId, bot);
                String greeting = bot.start();
                if (bot.getState() != BotState.WAITING_COMMAND) {
                    sendText(chatId, greeting); // чат новый: сначала знакомимся
                    return;
                }
                // чат уже знаком (например, после перезапуска бота) — приветствие не нужно
            }
            sendText(chatId, bot.replyLocation(latitude, longitude));
        } catch (Exception e) {
            System.err.println("Ошибка обработки геолокации из чата " + chatId + ": " + e);
            sendText(chatId, "Что-то пошло не так. Попробуй ещё раз.");
        }
    }

    private void handle(long chatId, String text) {
        try {
            WeatherBot bot = sessions.get(chatId);
            if (bot == null || text.equals("/start")) {
                bot = new WeatherBot(userBank, weatherService, chatId, geocoder, subscriptions);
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
                .replyMarkup(keyboardFor(chatId))   // кнопки под полем ввода
                .build();
        try {
            telegramClient.execute(message);
        } catch (TelegramApiException e) {
            System.err.println("Telegram API Error: " + e.getMessage());
        }
    }

    /**
     * Какие кнопки показать в этом чате. Когда бот ждёт команду, показываем все кнопки команд.
     * Пока идёт знакомство или ввод города, кнопки команд не нужны (нажатие «Погода» стало бы
     * именем или городом), поэтому остаётся только кнопка геолокации.
     */
    private ReplyKeyboardMarkup keyboardFor(long chatId) {
        WeatherBot bot = sessions.get(chatId);
        boolean waitingCommand = bot != null
                ? bot.getState() == BotState.WAITING_COMMAND
                : userBank.findByChatId(chatId) != null;  // сессии нет (после перезапуска), но чат знаком
        return waitingCommand ? commandsKeyboard : locationKeyboard;
    }

    private static KeyboardButton textButton(String text) {
        return KeyboardButton.builder().text(text).build();
    }

    /** Кнопки команд. Нажатие отправляет боту обычное сообщение с текстом кнопки. */
    private static ReplyKeyboardMarkup createCommandsKeyboard() {
        KeyboardRow weatherRow = new KeyboardRow();
        weatherRow.add(textButton("Погода"));
        weatherRow.add(textButton("Город"));

        KeyboardRow profileRow = new KeyboardRow();
        profileRow.add(textButton("Профиль"));
        profileRow.add(textButton("Рассылка"));
        profileRow.add(textButton("Выход"));

        KeyboardRow locationRow = new KeyboardRow();
        locationRow.add(locationButton());

        return ReplyKeyboardMarkup.builder()
                .keyboardRow(weatherRow)
                .keyboardRow(profileRow)
                .keyboardRow(locationRow)
                .resizeKeyboard(true)
                .build();
    }

    /** Клавиатура из одной кнопки, которая отправляет текущее местоположение пользователя. */
    private static ReplyKeyboardMarkup createLocationKeyboard() {
        KeyboardRow row = new KeyboardRow();
        row.add(locationButton());
        return ReplyKeyboardMarkup.builder()
                .keyboardRow(row)
                .resizeKeyboard(true)
                .build();
    }

    private static KeyboardButton locationButton() {
        return KeyboardButton.builder()
                .text(" Отправить геолокацию")
                .requestLocation(true)
                .build();
    }

    /**
     * Часовой пояс, в котором понимается время рассылки. По умолчанию — пояс компьютера,
     * на котором запущен бот; можно задать переменной окружения BOT_TIMEZONE (например, Asia/Yekaterinburg).
     */
    private static ZoneId subscriptionZone() {
        String name = System.getenv("BOT_TIMEZONE");
        if (name != null && !name.isBlank()) {
            try {
                return ZoneId.of(name.trim());
            } catch (DateTimeException e) {
                System.err.println("Неизвестный часовой пояс BOT_TIMEZONE=" + name + ", беру системный.");
            }
        }
        return ZoneId.systemDefault();
    }
}