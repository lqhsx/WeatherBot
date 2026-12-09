import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import weatherbot.bot.BotState;
import weatherbot.bot.WeatherBot;
import weatherbot.model.User;
import weatherbot.service.WeatherClient;
import weatherbot.service.WeatherService;
import weatherbot.storage.UserBank;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WeatherBotTest {
    private static final String UNKNOWN_COMMAND =
            "Неизвестная команда. Доступные команды: погода, город, профиль, выход.";

    /** Подставной клиент погоды: без сети, для неизвестного города возвращает null. */
    private static final WeatherClient FAKE_CLIENT = city -> switch (city) {
        case "пермь" -> "сегодня дождь, целый день идет дождь, +5°C.";
        case "москва" -> "сегодня облачно, возможен небольшой дождь, +15°C.";
        default -> null;
    };

    private UserBank userBank;
    private WeatherBot bot;

    @BeforeEach
    void setUp() {
        userBank = new UserBank();
        bot = new WeatherBot(userBank, newService());
    }

    private WeatherService newService() {
        return new WeatherService(FAKE_CLIENT);
    }

    /** Проводит знакомство: старт, имя, город. */
    private void register(String name, String city) {
        bot.start();
        bot.reply(name);
        bot.reply(city);
    }

    // ---------- Знакомство ----------

    @Test
    @DisplayName("start здоровается и спрашивает имя")
    void startGreetsAndAsksName() {
        String reply = bot.start();
        assertEquals("Привет! Я консольный погодный бот.\nДавай познакомимся. Как тебя зовут?", reply);
        assertEquals(BotState.WAITING_NAME, bot.getState());
    }

    @Test
    @DisplayName("После имени бот спрашивает город")
    void afterNameAsksCity() {
        bot.start();
        assertEquals("Из какого ты города?", bot.reply("Аня"));
        assertEquals(BotState.WAITING_CITY, bot.getState());
    }

    @Test
    @DisplayName("После города бот называет имя, ID и список команд")
    void afterCityShowsNameIdAndCommands() {
        bot.start();
        bot.reply("Аня");
        String reply = bot.reply("Пермь");
        assertEquals("Отлично, Аня! Твой ID в системе: 1\n" + WeatherBot.COMMANDS_HINT, reply);
        assertEquals(BotState.WAITING_COMMAND, bot.getState());
    }

    @Test
    @DisplayName("В подсказке нет удалённых команд «помощь» и «завтра»")
    void hintHasNoRemovedCommands() {
        assertFalse(WeatherBot.COMMANDS_HINT.contains("помощь"));
        assertFalse(WeatherBot.COMMANDS_HINT.contains("завтра"));
    }

    @Test
    @DisplayName("После знакомства пользователь сохраняется в хранилище")
    void userIsSavedToBank() {
        register("Аня", "Пермь");
        User user = bot.getCurrentUser();
        assertNotNull(user);
        assertEquals("Аня", user.getName());
        assertEquals("Пермь", user.getCity());
        assertSame(user, userBank.findById(user.getId()));
    }

    @Test
    @DisplayName("До окончания знакомства текущего пользователя нет")
    void noCurrentUserBeforeRegistration() {
        bot.start();
        assertNull(bot.getCurrentUser());
        bot.reply("Аня");
        assertNull(bot.getCurrentUser());
        assertNull(userBank.findById(1));
    }

    @Test
    @DisplayName("Имя, совпадающее с командой, не считается командой")
    void nameIsNotTreatedAsCommand() {
        bot.start();
        assertEquals("Из какого ты города?", bot.reply("выход"));
        assertFalse(bot.isFinished());
        assertEquals("Отлично, выход! Твой ID в системе: 1\n" + WeatherBot.COMMANDS_HINT,
                bot.reply("погода"));
        assertEquals("погода", bot.getCurrentUser().getCity());
    }

    @Test
    @DisplayName("Два бота с общим хранилищем выдают пользователям разные ID")
    void sharedBankGivesDifferentIds() {
        register("Аня", "Пермь");
        WeatherBot secondBot = new WeatherBot(userBank, newService());
        secondBot.start();
        secondBot.reply("Боря");
        assertTrue(secondBot.reply("Москва").contains("Твой ID в системе: 2"));
    }

    // ---------- Вернувшийся пользователь (консоль) ----------

    @Test
    @DisplayName("Вернувшийся пользователь узнаётся по имени, новый не создаётся")
    void returningUserIsRecognized() {
        register("Аня", "Пермь");

        WeatherBot secondBot = new WeatherBot(userBank, newService());
        secondBot.start();
        String reply = secondBot.reply("  аня ");

        assertEquals("С возвращением, Аня! Твой город: Пермь, ID: 1\n" + WeatherBot.COMMANDS_HINT, reply);
        assertEquals(BotState.WAITING_COMMAND, secondBot.getState());
        assertSame(userBank.findById(1), secondBot.getCurrentUser());
        assertNull(userBank.findById(2));
    }

    @Test
    @DisplayName("Вернувшийся пользователь сразу может пользоваться командами")
    void returningUserCanUseCommands() {
        register("Аня", "Пермь");

        WeatherBot secondBot = new WeatherBot(userBank, newService());
        secondBot.start();
        secondBot.reply("Аня");
        assertEquals("В Перми сегодня дождь, целый день идет дождь, +5°C.", secondBot.reply("погода"));
    }

    // ---------- Команды ----------

    @Test
    @DisplayName("Команда «погода» выдаёт прогноз для города пользователя")
    void weatherCommandUsesUserCity() {
        register("Аня", "Пермь");
        assertEquals("В Перми сегодня дождь, целый день идет дождь, +5°C.", bot.reply("погода"));
    }

    @Test
    @DisplayName("«погода <город>» показывает погоду в другом городе, не меняя свой")
    void weatherForOtherCity() {
        register("Аня", "Пермь");
        assertEquals("В Москве сегодня облачно, возможен небольшой дождь, +15°C.", bot.reply("погода москва"));
        assertEquals("Пермь", bot.getCurrentUser().getCity());
    }

    @Test
    @DisplayName("«погода <город>» понимает лишние пробелы и регистр")
    void weatherForOtherCityIgnoresSpacesAndCase() {
        register("Аня", "Пермь");
        assertEquals(bot.reply("погода москва"), bot.reply("  ПОГОДА    Москва  "));
    }

    @Test
    @DisplayName("Команда «погода» для города, который не нашёлся, выдаёт сообщение об ошибке")
    void weatherCommandForUnknownCity() {
        register("Аня", "Омск");
        assertTrue(bot.reply("погода").startsWith("Не удалось получить прогноз для города Омск"));
    }

    @Test
    @DisplayName("Команда «профиль» показывает имя, город и ID")
    void profileCommandShowsUserData() {
        register("Аня", "Пермь");
        assertEquals("Твой профиль: Имя - Аня, Город - Пермь, ID - 1", bot.reply("профиль"));
    }

    @Test
    @DisplayName("Регистр и пробелы в командах не важны")
    void commandsIgnoreCaseAndSpaces() {
        register("Аня", "Пермь");
        assertEquals(bot.reply("погода"), bot.reply("  ПОГОДА "));
        assertEquals(bot.reply("профиль"), bot.reply("Профиль"));
    }

    @Test
    @DisplayName("Неизвестная команда — подсказка со списком команд")
    void unknownCommandShowsHint() {
        register("Аня", "Пермь");
        assertEquals(UNKNOWN_COMMAND, bot.reply("привет"));
        assertEquals(UNKNOWN_COMMAND, bot.reply(""));
        assertEquals(BotState.WAITING_COMMAND, bot.getState());
    }

    @Test
    @DisplayName("Удалённые команды «помощь» и «завтра» теперь неизвестны")
    void removedCommandsAreUnknown() {
        register("Аня", "Пермь");
        assertEquals(UNKNOWN_COMMAND, bot.reply("помощь"));
        assertEquals(UNKNOWN_COMMAND, bot.reply("завтра"));
        assertEquals(UNKNOWN_COMMAND, bot.reply("завтра москва"));
    }

    @Test
    @DisplayName("Команды можно вводить сколько угодно раз")
    void commandsCanBeRepeated() {
        register("Аня", "Пермь");
        for (int i = 0; i < 5; i++) {
            assertEquals("Твой профиль: Имя - Аня, Город - Пермь, ID - 1", bot.reply("профиль"));
        }
        assertFalse(bot.isFinished());
    }

    // ---------- Смена города ----------

    @Test
    @DisplayName("«город» меняет город пользователя")
    void cityCommandChangesCity() {
        register("Аня", "Пермь");
        assertEquals("Твой текущий город: Пермь. Из какого города теперь?", bot.reply("город"));
        assertEquals(BotState.WAITING_NEW_CITY, bot.getState());

        assertEquals("Город изменён: Москва.", bot.reply("Москва"));
        assertEquals(BotState.WAITING_COMMAND, bot.getState());
        assertEquals("Москва", userBank.findById(1).getCity());
        assertEquals("В Москве сегодня облачно, возможен небольшой дождь, +15°C.", bot.reply("погода"));
        assertEquals("Твой профиль: Имя - Аня, Город - Москва, ID - 1", bot.reply("профиль"));
    }

    @Test
    @DisplayName("Во время смены города команда не выполняется, а считается названием города")
    void commandIsNotExecutedWhileChangingCity() {
        register("Аня", "Пермь");
        bot.reply("город");
        assertEquals("Город изменён: выход.", bot.reply("выход"));
        assertFalse(bot.isFinished());
    }

    @Test
    @DisplayName("Смена города не создаёт нового пользователя")
    void cityChangeDoesNotCreateUser() {
        register("Аня", "Пермь");
        bot.reply("город");
        bot.reply("Москва");
        assertNull(userBank.findById(2));
    }

    // ---------- Выход ----------

    @Test
    @DisplayName("Команда «выход» прощается и завершает диалог")
    void exitCommandFinishesDialog() {
        register("Аня", "Пермь");
        assertFalse(bot.isFinished());
        assertEquals("До встречи!", bot.reply("выход"));
        assertTrue(bot.isFinished());
        assertEquals(BotState.FINISHED, bot.getState());
    }

    @Test
    @DisplayName("После выхода бот не выполняет команды")
    void noCommandsAfterExit() {
        register("Аня", "Пермь");
        bot.reply("выход");
        assertEquals("Диалог завершён.", bot.reply("погода"));
        assertTrue(bot.isFinished());
    }

    // ---------- Чаты Telegram ----------

    @Test
    @DisplayName("Бот чата сохраняет пользователя вместе с chatId")
    void chatBotSavesChatId() {
        WeatherBot chatBot = new WeatherBot(userBank, newService(), 111);
        chatBot.start();
        chatBot.reply("Аня");
        chatBot.reply("Пермь");
        assertEquals(111, chatBot.getCurrentUser().getChatId());
        assertSame(chatBot.getCurrentUser(), userBank.findByChatId(111));
    }

    @Test
    @DisplayName("Два чата с одинаковым именем — два разных пользователя")
    void sameNameInDifferentChats() {
        WeatherBot first = new WeatherBot(userBank, newService(), 111);
        WeatherBot second = new WeatherBot(userBank, newService(), 222);
        first.start();
        first.reply("Аня");
        first.reply("Пермь");

        second.start();
        assertEquals("Из какого ты города?", second.reply("Аня")); // по имени в Telegram не ищем
        assertTrue(second.reply("Москва").contains("Твой ID в системе: 2"));
        assertEquals("Пермь", first.getCurrentUser().getCity());
        assertEquals("Москва", second.getCurrentUser().getCity());
    }

    @Test
    @DisplayName("Чат, который уже знакомился, узнаётся при start без вопросов")
    void knownChatIsRecognizedOnStart() {
        WeatherBot first = new WeatherBot(userBank, newService(), 111);
        first.start();
        first.reply("Аня");
        first.reply("Пермь");

        WeatherBot again = new WeatherBot(userBank, newService(), 111);
        assertEquals("С возвращением, Аня! Твой город: Пермь, ID: 1\n" + WeatherBot.COMMANDS_HINT,
                again.start());
        assertEquals(BotState.WAITING_COMMAND, again.getState());
        assertEquals("Твой профиль: Имя - Аня, Город - Пермь, ID - 1", again.reply("профиль"));
    }

    @Test
    @DisplayName("Новый чат при start спрашивает имя")
    void unknownChatIsAskedForName() {
        WeatherBot chatBot = new WeatherBot(userBank, newService(), 333);
        assertEquals("Привет! Я консольный погодный бот.\nДавай познакомимся. Как тебя зовут?",
                chatBot.start());
        assertEquals(BotState.WAITING_NAME, chatBot.getState());
    }

    @Test
    @DisplayName("После смены города чат узнаётся уже с новым городом")
    void changedCityIsRememberedByChat() {
        WeatherBot first = new WeatherBot(userBank, newService(), 111);
        first.start();
        first.reply("Аня");
        first.reply("Пермь");
        first.reply("город");
        first.reply("Москва");

        WeatherBot again = new WeatherBot(userBank, newService(), 111);
        assertTrue(again.start().contains("Твой город: Москва"));
    }

    @Test
    @DisplayName("Пользователь консоли и пользователь чата с одним именем не смешиваются")
    void consoleAndChatUsersAreSeparate() {
        register("Аня", "Пермь"); // консоль, chatId = 0

        WeatherBot chatBot = new WeatherBot(userBank, newService(), 111);
        chatBot.start();
        assertEquals("Из какого ты города?", chatBot.reply("Аня"));

        WeatherBot secondConsole = new WeatherBot(userBank, newService());
        secondConsole.start();
        assertTrue(secondConsole.reply("Аня").startsWith("С возвращением, Аня!"));
        assertEquals(1, secondConsole.getCurrentUser().getId());
    }
}
