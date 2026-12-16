package weatherbot.bot;

import weatherbot.model.User;
import weatherbot.service.ReverseGeocoder;
import weatherbot.service.WeatherService;
import weatherbot.storage.SubscriptionBank;
import weatherbot.storage.UserBank;

import java.time.LocalTime;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Логика диалога. Принимает строку от пользователя и возвращает строку-ответ.
 * Про консоль и Telegram ничего не знает, поэтому её можно тестировать без ввода с клавиатуры.
 * chatId = 0 означает консольный режим, любое другое значение - чат в Telegram.
 */
public class WeatherBot {
    public static final String COMMANDS_HINT =
            "Команды: погода, погода <город>, город, профиль, рассылка, выход.";

    private static final String UNKNOWN_COMMAND =
            "Неизвестная команда. Доступные команды: погода, город, профиль, рассылка, выход.";

    private final UserBank userBank;
    private final WeatherService weatherService;
    private final long chatId;
    private final ReverseGeocoder geocoder; // null, если определение по геолокации не подключено
    private final SubscriptionBank subscriptions; // null, если рассылка не подключена (консоль)

    private BotState state = BotState.WAITING_NAME;
    private String pendingName;
    private User currentUser;

    public WeatherBot(UserBank userBank, WeatherService weatherService) {
        this(userBank, weatherService, 0);
    }

    /** Бот для конкретного чата Telegram (chatId != 0), без определения города по геолокации. */
    public WeatherBot(UserBank userBank, WeatherService weatherService, long chatId) {
        this(userBank, weatherService, chatId, null);
    }

    /** Бот для чата Telegram, который умеет определять город по присланной геолокации. */
    public WeatherBot(UserBank userBank, WeatherService weatherService, long chatId,
                      ReverseGeocoder geocoder) {
        this(userBank, weatherService, chatId, geocoder, null);
    }

    /** Полный вариант для Telegram: с геолокацией и ежедневной рассылкой. */
    public WeatherBot(UserBank userBank, WeatherService weatherService, long chatId,
                      ReverseGeocoder geocoder, SubscriptionBank subscriptions) {
        this.userBank = userBank;
        this.weatherService = weatherService;
        this.chatId = chatId;
        this.geocoder = geocoder;
        this.subscriptions = subscriptions;
    }

    /** Первое сообщение бота. Если чат уже знаком, здороваемся сразу и не спрашиваем имя. */
    public String start() {
        User known = userBank.findByChatId(chatId); // для chatId = 0 вернёт null
        if (known != null) {
            currentUser = known;
            state = BotState.WAITING_COMMAND;
            return "С возвращением, " + known.getName() + "! Твой город: " + known.getCity()
                    + ", ID: " + known.getId() + "\n"
                    + COMMANDS_HINT;
        }
        state = BotState.WAITING_NAME;
        return "Привет! Я консольный погодный бот.\n"
                + "Давай познакомимся. Как тебя зовут?";
    }

    /** Обрабатывает одну строку ввода в зависимости от этапа диалога. */
    public String reply(String input) {
        return switch (state) {
            case WAITING_NAME -> handleName(input);
            case WAITING_CITY -> handleCity(input);
            case WAITING_NEW_CITY -> handleNewCity(input);
            case WAITING_COMMAND -> handleCommand(input);
            case FINISHED -> "Диалог завершён.";
        };
    }

    /**
     * Обрабатывает присланную геолокацию: определяет по координатам город и сохраняет его в профиль.
     * Работает на любом этапе после знакомства, а также когда бот ждёт город (при знакомстве
     * или после команды «город»): тогда геолокация заменяет ручной ввод города.
     */
    public String replyLocation(double latitude, double longitude) {
        if (state == BotState.FINISHED) {
            return "Диалог завершён.";
        }
        if (state == BotState.WAITING_NAME) {
            return "Сначала скажи, как тебя зовут.";
        }
        if (geocoder == null) {
            return "Определение города по геолокации сейчас недоступно. Напиши название города.";
        }

        String city = geocoder.findCity(latitude, longitude);
        if (city == null || city.isBlank()) {
            return "Не удалось определить город по геолокации. Напиши название города вручную.";
        }

        String found = "Определил по геолокации: " + city + ".\n";
        if (state == BotState.WAITING_CITY) {
            return found + handleCity(city);   // знакомство: город вместо ручного ввода
        }
        return found + handleNewCity(city);    // WAITING_COMMAND или WAITING_NEW_CITY
    }

    private String handleName(String name) {
        // по имени ищем только в консольном режиме, в Telegram пользователей различает chatId
        User known = chatId == 0 ? userBank.findByName(name) : null;
        if (known != null) {
            currentUser = known;
            state = BotState.WAITING_COMMAND;
            return "С возвращением, " + known.getName() + "! Твой город: " + known.getCity()
                    + ", ID: " + known.getId() + "\n"
                    + COMMANDS_HINT;
        }
        pendingName = name;
        state = BotState.WAITING_CITY;
        return "Из какого ты города?";
    }

    private String handleCity(String city) {
        currentUser = userBank.save(pendingName, city, chatId);
        pendingName = null;
        state = BotState.WAITING_COMMAND;
        return "Отлично, " + currentUser.getName() + "! Твой ID в системе: " + currentUser.getId() + "\n"
                + COMMANDS_HINT;
    }

    private String handleNewCity(String city) {
        currentUser = userBank.updateCity(currentUser.getId(), city);
        state = BotState.WAITING_COMMAND;
        return "Город изменён: " + currentUser.getCity() + ".";
    }

    private String handleCommand(String input) {
        // «погода пермь» -> команда «погода», аргумент «пермь»
        String[] parts = input.trim().split("\\s+", 2);
        String command = parts[0].toLowerCase();
        String argument = parts.length > 1 ? parts[1].trim() : "";
        String city = argument.isEmpty() ? currentUser.getCity() : argument;

        return switch (command) {
            case "выход" -> {
                state = BotState.FINISHED;
                yield "До встречи!";
            }
            case "погода" -> weatherService.getForecast(city);
            case "город" -> {
                state = BotState.WAITING_NEW_CITY;
                yield "Твой текущий город: " + currentUser.getCity() + ". Из какого города теперь?";
            }
            case "рассылка" -> handleSubscription(argument);
            case "профиль" -> "Твой профиль: Имя - " + currentUser.getName()
                    + ", Город - " + currentUser.getCity()
                    + ", ID - " + currentUser.getId();
            default -> UNKNOWN_COMMAND;
        };
    }

    /**
     * Команда «рассылка»: без аргумента показывает состояние, «рассылка 08:30» включает
     * ежедневную отправку погоды в это время, «рассылка выкл» выключает.
     */
    private String handleSubscription(String argument) {
        if (subscriptions == null || chatId == 0) {
            return "Рассылка работает только в Telegram.";
        }
        String arg = argument.trim().toLowerCase();

        if (arg.isEmpty()) {
            LocalTime time = subscriptions.find(chatId);
            return time == null
                    ? "Рассылка выключена. Чтобы включить, напиши, например: рассылка 08:00"
                    : "Рассылка включена: каждый день в " + formatTime(time)
                    + ". Выключить: рассылка выкл";
        }
        if (arg.equals("выкл") || arg.equals("выключить") || arg.equals("off")) {
            return subscriptions.unsubscribe(chatId)
                    ? "Рассылка выключена."
                    : "Рассылка и так выключена.";
        }

        LocalTime time = parseTime(arg);
        if (time == null) {
            return "Не понял время. Напиши в формате ЧЧ:ММ, например: рассылка 08:30";
        }
        subscriptions.subscribe(chatId, time);
        return "Готово! Буду присылать погоду каждый день в " + formatTime(time)
                + ". Город берётся из профиля (сейчас: " + currentUser.getCity() + ").";
    }

    private static final Pattern TIME = Pattern.compile("(\\d{1,2})[:.](\\d{2})");

    /** Понимает «8:30», «08:30», «8.30». @return время или null, если формат неверный */
    private static LocalTime parseTime(String text) {
        Matcher matcher = TIME.matcher(text);
        if (!matcher.matches()) {
            return null;
        }
        int hours = Integer.parseInt(matcher.group(1));
        int minutes = Integer.parseInt(matcher.group(2));
        if (hours > 23 || minutes > 59) {
            return null;
        }
        return LocalTime.of(hours, minutes);
    }

    private static String formatTime(LocalTime time) {
        return String.format("%02d:%02d", time.getHour(), time.getMinute());
    }

    public BotState getState() {
        return state;
    }

    public boolean isFinished() {
        return state == BotState.FINISHED;
    }

    /** @return текущий пользователь или {@code null}, если знакомство ещё не закончено */
    public User getCurrentUser() {
        return currentUser;
    }
}
