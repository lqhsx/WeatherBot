package weatherbot.storage;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.LocalTime;
import java.time.format.DateTimeParseException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Подписки на ежедневную рассылку погоды: для каждого чата хранится время отправки.
 * Если передан файл, подписки читаются из него при создании, а каждое изменение
 * дописывается в конец
 * Если строк про один чат несколько, действует последняя.
 * Все методы синхронизированы: хранилищем пользуются и обработчики сообщений, и планировщик.
 * Без файла хранилище работает только в памяти.
 */
public class SubscriptionBank {
    private static final String SEPARATOR = "\t";
    private static final String OFF = "off";

    private final Map<Long, LocalTime> subscriptions = new HashMap<>();
    private final Path file;

    /** Хранилище только в памяти, без файла. */
    public SubscriptionBank() {
        this.file = null;
    }

    /** Хранилище, связанное с файлом. Если файл уже есть, подписки загружаются из него. */
    public SubscriptionBank(Path file) {
        this.file = file;
        load();
    }

    /** Включает рассылку для чата в указанное время (если подписка была, время заменяется). */
    public synchronized void subscribe(long chatId, LocalTime time) {
        LocalTime minutes = time.withSecond(0).withNano(0);
        subscriptions.put(chatId, minutes);
        append(chatId + SEPARATOR + minutes);
    }

    /** Выключает рассылку.  */
    public synchronized boolean unsubscribe(long chatId) {
        boolean existed = subscriptions.remove(chatId) != null;
        if (existed) {
            append(chatId + SEPARATOR + OFF);
        }
        return existed;
    }

    /** время рассылки чата, если чат не подписан */
    public synchronized LocalTime find(long chatId) {
        return subscriptions.get(chatId);
    }

    /** @return копия всех подписок (чтобы можно было спокойно перебирать без блокировки) */
    public synchronized Map<Long, LocalTime> all() {
        return new HashMap<>(subscriptions);
    }

    private void load() {
        if (!Files.exists(file)) {
            return;
        }
        List<String> lines;
        try {
            lines = Files.readAllLines(file, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException("Не удалось прочитать файл подписок: " + file, e);
        }
        for (String line : lines) {
            String[] parts = line.split(SEPARATOR, -1);
            if (parts.length != 2) {
                continue; // пустая или испорченная строка
            }
            try {
                long chatId = Long.parseLong(parts[0].trim());
                String value = parts[1].trim();
                if (value.equals(OFF)) {
                    subscriptions.remove(chatId);
                } else {
                    subscriptions.put(chatId, LocalTime.parse(value));
                }
            } catch (NumberFormatException | DateTimeParseException e) {
                // испорченную строку пропускаем
            }
        }
    }

    private void append(String line) {
        if (file == null) {
            return;
        }
        try {
            Files.writeString(file, line + System.lineSeparator(), StandardCharsets.UTF_8,
                    StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (IOException e) {
            throw new UncheckedIOException("Не удалось записать подписку в файл: " + file, e);
        }
    }
}
