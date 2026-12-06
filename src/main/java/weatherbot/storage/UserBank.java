package weatherbot.storage;

import weatherbot.model.User;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Хранилище пользователей. Выдаёт каждому новому пользователю уникальный ID.
 * Если передан файл, при создании хранилища из него читаются все ранее сохранённые
 * пользователи, а каждое изменение сразу дописывается в конец файла.
 * Если в файле несколько строк с одним ID, действует последняя (так хранится смена города).
 * Все методы синхронизированы, поэтому хранилищем можно пользоваться из нескольких потоков.
 * Без файла хранилище работает только в памяти
 */
public class UserBank {
    private static final String SEPARATOR = "\t";

    private final Map<Long, User> users = new HashMap<>();
    private final Path file;
    private long idCounter = 1;

    /** Хранилище только в памяти, без файла. */
    public UserBank() {
        this.file = null;
    }

    /**
     * Хранилище, связанное с файлом. Если файл уже есть, пользователи загружаются из него.
     * Если файла нет, он будет создан при первом сохранении.
     */
    public UserBank(Path file) {
        this.file = file;
        load();
    }

    /** Сохраняет консольного пользователя (без чата). */
    public synchronized User save(String name, String city) {
        return save(name, city, 0);
    }

    /** Сохраняет пользователя, привязанного к чату (chatId != 0). */
    public synchronized User save(String name, String city, long chatId) {
        User newUser = new User(idCounter++, clean(name), clean(city), chatId);
        users.put(newUser.getId(), newUser);
        appendToFile(newUser);
        return newUser;
    }

    public synchronized User findById(long id) {
        return users.get(id);
    }

    /** @return пользователь этого чата или {@code null}; для chatId = 0 всегда {@code null} */
    public synchronized User findByChatId(long chatId) {
        if (chatId == 0) {
            return null;
        }
        for (User user : users.values()) {
            if (user.getChatId() == chatId) {
                return user;
            }
        }
        return null;
    }

    /**
     * Ищет консольного пользователя по имени без учёта регистра и пробелов по краям.
     * Пользователи Telegram не участвуют: они узнаются по chatId.
     * Если таких несколько, возвращает последнего добавленного (с наибольшим ID).
     */
    public synchronized User findByName(String name) {
        String wanted = clean(name).trim();
        User found = null;
        for (User user : users.values()) {
            if (user.getChatId() == 0
                    && user.getName().trim().equalsIgnoreCase(wanted)
                    && (found == null || user.getId() > found.getId())) {
                found = user;
            }
        }
        return found;
    }

    /**
     * Меняет город пользователя (ID, имя и чат остаются прежними) и записывает изменение в файл.
     *
     * @throws IllegalArgumentException если пользователя с таким ID нет
     */
    public synchronized User updateCity(long id, String newCity) {
        User old = users.get(id);
        if (old == null) {
            throw new IllegalArgumentException("Нет пользователя с ID " + id);
        }
        User updated = new User(id, old.getName(), clean(newCity), old.getChatId());
        users.put(id, updated);
        appendToFile(updated);
        return updated;
    }

    /** Читает пользователей из файла и выставляет счётчик ID после самого большого из них. */
    private void load() {
        if (!Files.exists(file)) {
            return;
        }
        List<String> lines;
        try {
            lines = Files.readAllLines(file, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException("Не удалось прочитать файл пользователей: " + file, e);
        }
        for (String line : lines) {
            User user = parse(line);
            if (user == null) {
                continue; // пустая или испорченная строка — пропускаем
            }
            users.put(user.getId(), user); // более поздняя строка с тем же ID заменяет раннюю
            idCounter = Math.max(idCounter, user.getId() + 1);
        }
    }

    private static User parse(String line) {
        String[] parts = line.split(SEPARATOR, -1);
        if (parts.length != 3 && parts.length != 4) {
            return null;
        }
        try {
            long id = Long.parseLong(parts[0].trim());
            long chatId = parts.length == 4 ? Long.parseLong(parts[3].trim()) : 0;
            return new User(id, parts[1], parts[2], chatId);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private void appendToFile(User user) {
        if (file == null) {
            return;
        }
        String line = user.getId() + SEPARATOR + user.getName() + SEPARATOR + user.getCity()
                + (user.getChatId() != 0 ? SEPARATOR + user.getChatId() : "")
                + System.lineSeparator();
        try {
            Files.writeString(file, line, StandardCharsets.UTF_8,
                    StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (IOException e) {
            throw new UncheckedIOException("Не удалось записать пользователя в файл: " + file, e);
        }
    }

    /** Убирает из значения символы, которые сломали бы формат файла. */
    private static String clean(String value) {
        return value.replace(SEPARATOR, " ").replace("\r", " ").replace("\n", " ");
    }
}
