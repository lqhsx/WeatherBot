package weatherbot.bot;

import weatherbot.model.User;
import weatherbot.service.WeatherService;
import weatherbot.storage.UserBank;

/**
 * Логика диалога. Принимает строку от пользователя и возвращает строку-ответ.
 * Про консоль и Telegram ничего не знает, поэтому её можно тестировать без ввода с клавиатуры.
 * chatId = 0 означает консольный режим, любое другое значение - чат в Telegram.
 */
public class WeatherBot {
    public static final String COMMANDS_HINT =
            "Команды: погода, погода <город>, город, профиль, выход.";

    private static final String UNKNOWN_COMMAND =
            "Неизвестная команда. Доступные команды: погода, город, профиль, выход.";

    private final UserBank userBank;
    private final WeatherService weatherService;
    private final long chatId;

    private BotState state = BotState.WAITING_NAME;
    private String pendingName;
    private User currentUser;

    public WeatherBot(UserBank userBank, WeatherService weatherService) {
        this(userBank, weatherService, 0);
    }

    /** Бот для конкретного чата Telegram (chatId != 0). */
    public WeatherBot(UserBank userBank, WeatherService weatherService, long chatId) {
        this.userBank = userBank;
        this.weatherService = weatherService;
        this.chatId = chatId;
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
            case "профиль" -> "Твой профиль: Имя - " + currentUser.getName()
                    + ", Город - " + currentUser.getCity()
                    + ", ID - " + currentUser.getId();
            default -> UNKNOWN_COMMAND;
        };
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