package weatherbot.service;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import weatherbot.model.User;
import weatherbot.storage.SubscriptionBank;
import weatherbot.storage.UserBank;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class DailyForecastSchedulerTest {

    @Mock
    private SubscriptionBank subscriptions;
    @Mock
    private UserBank userBank;
    @Mock
    private WeatherService weatherService;
    @Mock
    private MessageSender sender;

    private DailyForecastScheduler scheduler;

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 17);

    @BeforeEach
    void setUp() {
        scheduler = new DailyForecastScheduler(subscriptions, userBank, weatherService, sender);
    }

    @Test
    void sendsForecastWhenTimeMatchesExactly() {
        long chatId = 100L;
        LocalTime subTime = LocalTime.of(8, 0);
        LocalDateTime now = TODAY.atTime(8, 0);

        User user = mock(User.class);
        when(user.getCity()).thenReturn("Moscow");
        when(subscriptions.all()).thenReturn(Map.of(chatId, subTime));
        when(userBank.findByChatId(chatId)).thenReturn(user);
        when(weatherService.getForecast("Moscow")).thenReturn("+5°C, ясно");

        List<Long> delivered = scheduler.sendDue(now);

        assertEquals(List.of(chatId), delivered);
        verify(sender).send(chatId, "Ежедневная рассылка.\n+5°C, ясно");
    }

    @Test
    void sendsForecastInsideTwoMinuteWindow() {
        long chatId = 100L;
        LocalTime subTime = LocalTime.of(8, 0);
        LocalDateTime now = TODAY.atTime(8, 1, 59); // последняя секунда окна

        User user = mock(User.class);
        when(user.getCity()).thenReturn("London");
        when(subscriptions.all()).thenReturn(Map.of(chatId, subTime));
        when(userBank.findByChatId(chatId)).thenReturn(user);
        when(weatherService.getForecast("London")).thenReturn("+10°C");

        List<Long> delivered = scheduler.sendDue(now);

        assertEquals(List.of(chatId), delivered);
        verify(sender).send(eq(chatId), anyString());
    }

    @Test
    void doesNotSendBeforeScheduledTime() {
        long chatId = 100L;
        when(subscriptions.all()).thenReturn(Map.of(chatId, LocalTime.of(8, 0)));

        List<Long> delivered = scheduler.sendDue(TODAY.atTime(7, 59, 59));

        assertTrue(delivered.isEmpty());
        verifyNoInteractions(userBank, weatherService, sender);
    }

    @Test
    void skipsForecastWhenWindowExpired() {
        long chatId = 100L;
        when(subscriptions.all()).thenReturn(Map.of(chatId, LocalTime.of(8, 0)));

        // Ровно через 2 минуты окно уже закрыто (now.isBefore(scheduled.plus(WINDOW)) == false)
        List<Long> delivered = scheduler.sendDue(TODAY.atTime(8, 2, 0));

        assertTrue(delivered.isEmpty());
        verifyNoInteractions(userBank, weatherService, sender);
    }

    @Test
    void doesNotSendTwiceForSameDayAndTime() {
        long chatId = 100L;
        LocalTime subTime = LocalTime.of(8, 0);

        User user = mock(User.class);
        when(user.getCity()).thenReturn("Berlin");
        when(subscriptions.all()).thenReturn(Map.of(chatId, subTime));
        when(userBank.findByChatId(chatId)).thenReturn(user);
        when(weatherService.getForecast("Berlin")).thenReturn("+3°C");

        List<Long> first = scheduler.sendDue(TODAY.atTime(8, 0, 10));
        List<Long> second = scheduler.sendDue(TODAY.atTime(8, 0, 40));

        assertEquals(List.of(chatId), first);
        assertTrue(second.isEmpty());
        verify(sender, times(1)).send(eq(chatId), anyString());
    }

    @Test
    void sendsAgainOnNextDay() {
        long chatId = 100L;
        LocalTime subTime = LocalTime.of(8, 0);

        User user = mock(User.class);
        when(user.getCity()).thenReturn("Paris");
        when(subscriptions.all()).thenReturn(Map.of(chatId, subTime));
        when(userBank.findByChatId(chatId)).thenReturn(user);
        when(weatherService.getForecast("Paris")).thenReturn("+7°C");

        List<Long> day1 = scheduler.sendDue(TODAY.atTime(8, 0));
        List<Long> day2 = scheduler.sendDue(TODAY.plusDays(1).atTime(8, 0));

        assertEquals(List.of(chatId), day1);
        assertEquals(List.of(chatId), day2);
        verify(sender, times(2)).send(eq(chatId), anyString());
    }

    @Test
    void skipsWhenUserNotFound() {
        long chatId = 404L;
        when(subscriptions.all()).thenReturn(Map.of(chatId, LocalTime.of(8, 0)));
        when(userBank.findByChatId(chatId)).thenReturn(null);

        List<Long> delivered = scheduler.sendDue(TODAY.atTime(8, 0));

        assertTrue(delivered.isEmpty());
        verifyNoInteractions(weatherService, sender);
    }

    @Test
    void doesNotRetryAfterWeatherServiceException() {
        long chatId = 100L;
        LocalTime subTime = LocalTime.of(8, 0);

        User user = mock(User.class);
        when(user.getCity()).thenReturn("Tokyo");
        when(subscriptions.all()).thenReturn(Map.of(chatId, subTime));
        when(userBank.findByChatId(chatId)).thenReturn(user);
        when(weatherService.getForecast("Tokyo")).thenThrow(new RuntimeException("API timeout"));

        List<Long> first = scheduler.sendDue(TODAY.atTime(8, 0, 5));
        List<Long> second = scheduler.sendDue(TODAY.atTime(8, 0, 35));

        assertTrue(first.isEmpty());
        assertTrue(second.isEmpty());
        verify(weatherService, times(1)).getForecast("Tokyo");
        verifyNoInteractions(sender);
    }

    @Test
    void continuesSendingToOtherUsersWhenOneFails() {
        long failChatId = 1L;
        long okChatId = 2L;
        LocalTime subTime = LocalTime.of(9, 0);

        User failUser = mock(User.class);
        when(failUser.getCity()).thenReturn("BadCity");
        User okUser = mock(User.class);
        when(okUser.getCity()).thenReturn("GoodCity");

        when(subscriptions.all()).thenReturn(Map.of(
                failChatId, subTime,
                okChatId, subTime
        ));
        when(userBank.findByChatId(failChatId)).thenReturn(failUser);
        when(userBank.findByChatId(okChatId)).thenReturn(okUser);
        when(weatherService.getForecast("BadCity")).thenThrow(new RuntimeException("boom"));
        when(weatherService.getForecast("GoodCity")).thenReturn("+15°C");

        List<Long> delivered = scheduler.sendDue(TODAY.atTime(9, 0));

        assertEquals(List.of(okChatId), delivered);
        verify(sender, never()).send(eq(failChatId), anyString());
        verify(sender).send(okChatId, "Ежедневная рассылка.\n+15°C");
    }

    @Test
    void startAndStopAreIdempotent() {
        assertDoesNotThrow(() -> {
            scheduler.start(java.time.ZoneId.of("UTC"));
            scheduler.start(java.time.ZoneId.of("UTC")); // повторный вызов не должен падать
            scheduler.stop();
            scheduler.stop(); // повторная остановка безопасна
        });
    }
}
