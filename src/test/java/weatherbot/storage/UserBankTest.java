package weatherbot.storage;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import weatherbot.model.User;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

class UserBankTest {
    private UserBank bank;

    @BeforeEach
    void setUp() {
        bank = new UserBank();
    }

    // ---------- Работа в памяти ----------

    @Test
    @DisplayName("save сохраняет имя и город пользователя")
    void saveKeepsNameAndCity() {
        User user = bank.save("Аня", "Пермь");
        assertEquals("Аня", user.getName());
        assertEquals("Пермь", user.getCity());
    }

    @Test
    @DisplayName("Первый пользователь получает ID 1")
    void firstUserGetsIdOne() {
        assertEquals(1, bank.save("Аня", "Пермь").getId());
    }

    @Test
    @DisplayName("Каждый следующий пользователь получает ID на 1 больше")
    void idsIncreaseByOne() {
        User first = bank.save("Аня", "Пермь");
        User second = bank.save("Боря", "Москва");
        User third = bank.save("Вика", "Челябинск");
        assertEquals(1, first.getId());
        assertEquals(2, second.getId());
        assertEquals(3, third.getId());
    }

    @Test
    @DisplayName("Пользователи с одинаковыми данными получают разные ID")
    void sameDataGetsDifferentIds() {
        User first = bank.save("Аня", "Пермь");
        User second = bank.save("Аня", "Пермь");
        assertNotEquals(first.getId(), second.getId());
    }

    @Test
    @DisplayName("findById находит сохранённого пользователя")
    void findByIdReturnsSavedUser() {
        User saved = bank.save("Аня", "Пермь");
        bank.save("Боря", "Москва");
        assertSame(saved, bank.findById(saved.getId()));
    }

    @Test
    @DisplayName("findById возвращает null для несуществующего ID")
    void findByIdReturnsNullForUnknownId() {
        bank.save("Аня", "Пермь");
        assertNull(bank.findById(42));
        assertNull(bank.findById(0));
    }

    @Test
    @DisplayName("В пустом хранилище никого нет")
    void emptyBankFindsNobody() {
        assertNull(bank.findById(1));
    }

    @Test
    @DisplayName("У разных хранилищ свои счётчики ID")
    void banksHaveIndependentCounters() {
        bank.save("Аня", "Пермь");
        UserBank otherBank = new UserBank();
        assertEquals(1, otherBank.save("Боря", "Москва").getId());
    }

    // ---------- Поиск по имени ----------

    @Test
    @DisplayName("findByName ищет без учёта регистра и пробелов по краям")
    void findByNameIgnoresCaseAndSpaces() {
        User saved = bank.save("Аня", "Пермь");
        assertSame(saved, bank.findByName("  аНЯ "));
    }

    @Test
    @DisplayName("findByName возвращает null, если такого имени нет")
    void findByNameReturnsNullForUnknownName() {
        bank.save("Аня", "Пермь");
        assertNull(bank.findByName("Боря"));
    }

    @Test
    @DisplayName("Если имён несколько, findByName возвращает последнего добавленного")
    void findByNameReturnsLatestDuplicate() {
        bank.save("Аня", "Пермь");
        User second = bank.save("Аня", "Москва");
        assertSame(second, bank.findByName("Аня"));
    }

    @Test
    @DisplayName("findByName не находит пользователей Telegram")
    void findByNameIgnoresTelegramUsers() {
        bank.save("Аня", "Пермь", 777);
        assertNull(bank.findByName("Аня"));
    }

    // ---------- Чаты Telegram ----------

    @Test
    @DisplayName("Консольный пользователь сохраняется с chatId = 0")
    void consoleUserHasZeroChatId() {
        assertEquals(0, bank.save("Аня", "Пермь").getChatId());
    }

    @Test
    @DisplayName("Пользователь привязывается к чату, findByChatId его находит")
    void findByChatId() {
        User saved = bank.save("Аня", "Пермь", 777);
        bank.save("Аня", "Москва", 888);
        assertSame(saved, bank.findByChatId(777));
        assertNull(bank.findByChatId(999));
    }

    @Test
    @DisplayName("findByChatId(0) всегда null, даже если есть консольные пользователи")
    void findByChatIdZeroIsNull() {
        bank.save("Аня", "Пермь");
        assertNull(bank.findByChatId(0));
    }

    @Test
    @DisplayName("Два чата с одинаковым именем — два разных пользователя")
    void sameNameInDifferentChats() {
        User first = bank.save("Аня", "Пермь", 111);
        User second = bank.save("Аня", "Москва", 222);
        assertNotEquals(first.getId(), second.getId());
        assertEquals("Пермь", bank.findByChatId(111).getCity());
        assertEquals("Москва", bank.findByChatId(222).getCity());
    }

    // ---------- Смена города ----------

    @Test
    @DisplayName("updateCity меняет город, ID, имя и чат остаются")
    void updateCityChangesCity() {
        User user = bank.save("Аня", "Пермь", 777);
        User updated = bank.updateCity(user.getId(), "Москва");
        assertEquals(user.getId(), updated.getId());
        assertEquals("Аня", updated.getName());
        assertEquals(777, updated.getChatId());
        assertEquals("Москва", bank.findById(user.getId()).getCity());
        assertSame(updated, bank.findByChatId(777));
    }

    @Test
    @DisplayName("updateCity для несуществующего ID бросает исключение")
    void updateCityUnknownId() {
        assertThrows(IllegalArgumentException.class, () -> bank.updateCity(42, "Москва"));
    }

    // ---------- Несколько потоков ----------

    @Test
    @DisplayName("При параллельном сохранении все ID уникальны")
    void concurrentSavesGiveUniqueIds() throws Exception {
        int threads = 8;
        int perThread = 50;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        Set<Long> ids = ConcurrentHashMap.newKeySet();
        List<Future<?>> futures = new ArrayList<>();
        for (int t = 0; t < threads; t++) {
            long chat = t + 1L;
            futures.add(pool.submit(() -> {
                for (int i = 0; i < perThread; i++) {
                    ids.add(bank.save("Имя" + chat + "_" + i, "Пермь", chat).getId());
                }
            }));
        }
        for (Future<?> future : futures) {
            future.get();
        }
        pool.shutdown();
        assertEquals(threads * perThread, ids.size());
    }

    // ---------- Сохранение в файл ----------

    @Test
    @DisplayName("Если файла нет, хранилище пустое и ID начинаются с 1")
    void missingFileGivesEmptyBank(@TempDir Path dir) {
        Path file = dir.resolve("users.txt");
        UserBank fileBank = new UserBank(file);
        assertNull(fileBank.findById(1));
        assertFalse(Files.exists(file));
        assertEquals(1, fileBank.save("Аня", "Пермь").getId());
    }

    @Test
    @DisplayName("save дописывает пользователя в файл")
    void saveAppendsLineToFile(@TempDir Path dir) throws IOException {
        Path file = dir.resolve("users.txt");
        UserBank fileBank = new UserBank(file);
        fileBank.save("Аня", "Пермь");
        fileBank.save("Боря", "Москва");
        List<String> lines = Files.readAllLines(file, StandardCharsets.UTF_8);
        assertEquals(List.of("1\tАня\tПермь", "2\tБоря\tМосква"), lines);
    }

    @Test
    @DisplayName("Новое хранилище читает пользователей, сохранённые прошлым запуском")
    void usersAreLoadedOnStart(@TempDir Path dir) {
        Path file = dir.resolve("users.txt");
        UserBank first = new UserBank(file);
        first.save("Аня", "Пермь");
        first.save("Боря", "Москва");

        UserBank second = new UserBank(file);
        User anya = second.findById(1);
        assertNotNull(anya);
        assertEquals("Аня", anya.getName());
        assertEquals("Пермь", anya.getCity());
        assertEquals("Москва", second.findById(2).getCity());
    }

    @Test
    @DisplayName("После загрузки ID продолжаются, а не начинаются заново")
    void idsContinueAfterLoad(@TempDir Path dir) {
        Path file = dir.resolve("users.txt");
        UserBank first = new UserBank(file);
        first.save("Аня", "Пермь");
        first.save("Боря", "Москва");

        assertEquals(3, new UserBank(file).save("Вика", "Челябинск").getId());
    }

    @Test
    @DisplayName("Пустые и испорченные строки в файле пропускаются")
    void brokenLinesAreSkipped(@TempDir Path dir) throws IOException {
        Path file = dir.resolve("users.txt");
        Files.writeString(file, "1\tАня\tПермь\n\nмусор\nабв\tБоря\tМосква\n5\tВика\tЧелябинск\n",
                StandardCharsets.UTF_8);

        UserBank fileBank = new UserBank(file);
        assertEquals("Аня", fileBank.findById(1).getName());
        assertEquals("Вика", fileBank.findById(5).getName());
        assertEquals(6, fileBank.save("Гена", "Омск").getId());
    }

    @Test
    @DisplayName("Строки с неверным chatId или лишними колонками пропускаются")
    void linesWithBadChatIdAreSkipped(@TempDir Path dir) throws IOException {
        Path file = dir.resolve("users.txt");
        Files.writeString(file,
                "1\tАня\tПермь\tabc\n"
                        + "2\tБоря\tМосква\t1\t2\n"
                        + "3\tВика\tОмск\t555\n",
                StandardCharsets.UTF_8);

        UserBank fileBank = new UserBank(file);
        assertNull(fileBank.findById(1));
        assertNull(fileBank.findById(2));
        assertEquals(555, fileBank.findById(3).getChatId());
    }

    @Test
    @DisplayName("Табуляция в имени не ломает файл")
    void tabInNameDoesNotBreakFile(@TempDir Path dir) {
        Path file = dir.resolve("users.txt");
        new UserBank(file).save("Анна\tМария", "Пермь");

        User loaded = new UserBank(file).findById(1);
        assertEquals("Анна Мария", loaded.getName());
        assertEquals("Пермь", loaded.getCity());
    }

    @Test
    @DisplayName("Смена города сохраняется в файл и читается при следующем запуске")
    void updatedCityIsPersisted(@TempDir Path dir) {
        Path file = dir.resolve("users.txt");
        UserBank first = new UserBank(file);
        first.save("Аня", "Пермь");
        first.updateCity(1, "Москва");

        UserBank second = new UserBank(file);
        assertEquals("Москва", second.findById(1).getCity());
        assertEquals(2, second.save("Боря", "Омск").getId());
    }

    @Test
    @DisplayName("chatId сохраняется в файл, консольным пользователям колонка не добавляется")
    void chatIdIsPersisted(@TempDir Path dir) throws IOException {
        Path file = dir.resolve("users.txt");
        UserBank first = new UserBank(file);
        first.save("Аня", "Пермь", 777);
        first.save("Боря", "Омск");
        first.updateCity(1, "Москва");

        assertEquals(List.of("1\tАня\tПермь\t777", "2\tБоря\tОмск", "1\tАня\tМосква\t777"),
                Files.readAllLines(file, StandardCharsets.UTF_8));

        UserBank second = new UserBank(file);
        assertEquals("Москва", second.findByChatId(777).getCity());
        assertEquals(0, second.findById(2).getChatId());
    }
}
