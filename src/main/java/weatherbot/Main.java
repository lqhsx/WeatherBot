package weatherbot;

import org.telegram.telegrambots.longpolling.TelegramBotsLongPollingApplication;
import weatherbot.bot.WeatherBot;
import weatherbot.console.ConsoleBot;
import weatherbot.console.TelegramBot;
import weatherbot.service.OpenMeteoClient;
import weatherbot.service.WeatherService;
import weatherbot.storage.UserBank;

import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Scanner;

/**
 * Точка входа. Здесь только собираются части программы и запускается консоль.
 */
public class Main {
    public static void main(String[] args) throws Exception {
        UserBank userBank = new UserBank(Path.of("users.txt"));
        WeatherService weatherService = new WeatherService(new OpenMeteoClient());

        String token = System.getenv("BOT_TOKEN");
        if (token == null || token.isEmpty()) {
            WeatherBot bot = new WeatherBot(userBank, weatherService);
            Scanner scanner = new Scanner(System.in, StandardCharsets.UTF_8);
            PrintStream out = new PrintStream(System.out, true, StandardCharsets.UTF_8);
            new ConsoleBot(bot, scanner, out).run();
            return;
        }
        TelegramBotsLongPollingApplication botsApplication = new TelegramBotsLongPollingApplication();
        botsApplication.registerBot(token,  new TelegramBot(userBank, token, weatherService));
        System.out.println("Бот запущен");
        Thread.currentThread().join();

    }


}