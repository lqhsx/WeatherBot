package weatherbot.service;

import weatherbot.model.User;
import weatherbot.storage.SubscriptionBank;
import weatherbot.storage.UserBank;

import java.time.Duration;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * Ежедневная рассылка погоды. Раз в 30 секунд проверяет подписки и отправляет прогноз тем,
 * чьё время наступило.
 *
 * прогноз отправляется один раз в день на каждое выбранное время; если время
 * наступило давно (бот был выключен), рассылка за это время пропускается
 */
public class DailyForecastScheduler {
    private static final long WINDOW_MINUTES = 2;
    private static final Duration WINDOW = Duration.ofMinutes(WINDOW_MINUTES);
    private static final long CHECK_PERIOD_SECONDS = 30;

    private final SubscriptionBank subscriptions;
    private final UserBank userBank;
    private final WeatherService weatherService;
    private final MessageSender sender;

    /** Для какого назначенного момента уже отправляли рассылку чату (чтобы не слать дважды). */
    private final Map<Long, LocalDateTime> lastDelivered = new HashMap<>();

    private ScheduledExecutorService executor;

    public DailyForecastScheduler(SubscriptionBank subscriptions, UserBank userBank,
                                  WeatherService weatherService, MessageSender sender) {
        this.subscriptions = subscriptions;
        this.userBank = userBank;
        this.weatherService = weatherService;
        this.sender = sender;
    }

    /** Запускает проверку в фоновом потоке. Время подписок понимается в указанном часовом поясе. */
    public synchronized void start(ZoneId zone) {
        if (executor != null) {
            return;
        }
        executor = Executors.newSingleThreadScheduledExecutor(task -> {
            Thread thread = new Thread(task, "daily-forecast");
            thread.setDaemon(true); // не мешает программе завершиться
            return thread;
        });
        executor.scheduleWithFixedDelay(() -> {
            try {
                sendDue(LocalDateTime.now(zone));
            } catch (Throwable e) { // поток планировщика не должен умирать из-за одной ошибки
                System.err.println("Ошибка рассылки: " + e);
            }
        }, 5, CHECK_PERIOD_SECONDS, TimeUnit.SECONDS);
    }

    public synchronized void stop() {
        if (executor != null) {
            executor.shutdownNow();
            executor = null;
        }
    }


    public synchronized List<Long> sendDue(LocalDateTime now) {
        List<Long> delivered = new ArrayList<>();
        for (Map.Entry<Long, java.time.LocalTime> entry : subscriptions.all().entrySet()) {
            long chatId = entry.getKey();
            LocalDateTime scheduled = now.toLocalDate().atTime(entry.getValue());

            boolean isTime = !now.isBefore(scheduled) && now.isBefore(scheduled.plus(WINDOW));
            if (!isTime || scheduled.equals(lastDelivered.get(chatId))) {
                continue;
            }

            User user = userBank.findByChatId(chatId);
            if (user == null) {
                continue; // подписка есть, а пользователя нет — слать некому
            }

            // отмечаем до отправки: если что-то сломается, не будем повторять каждые 30 секунд
            lastDelivered.put(chatId, scheduled);
            try {
                String forecast = weatherService.getForecast(user.getCity());
                sender.send(chatId, "Ежедневная рассылка.\n" + forecast);
                delivered.add(chatId);
            } catch (Exception e) {
                System.err.println("Не удалось отправить рассылку в чат " + chatId + ": " + e);
            }
        }
        return delivered;
    }
}
