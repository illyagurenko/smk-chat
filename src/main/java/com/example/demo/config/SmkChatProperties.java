package com.example.demo.config;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * Класс-хранилище настроек приложения.
 * Он автоматически связывается с файлом application.yml
 * Лимиты и CORS для сигналинга и комнат.
 */
@Component// Делает этот класс бином (объектом), которым управляет Spring
// Говорит Спрингу: "Ищи в application.yml все настройки,
// которые начинаются на 'smkchat.', и подставляй их сюда"
@ConfigurationProperties(prefix = "smkchat")
@Getter
@Setter
public class SmkChatProperties {

    /** Макс. участников в одной комнате (mesh). */
    private int maxParticipantsPerRoom = 32;

    /** Длины полей join / чата */
    private int maxRoomIdLength = 64;
    private int maxUserIdLength = 96;
    private int maxUserNameLength = 40;
    private int maxChatMessageLength = 2000;

    /**
     * Разрешённые Origin для WebSocket (через запятую). Для продакшена: https://домен
     * Значение "*" — любой origin (для разработки).
     */
    private String websocketAllowedOrigins = "*";

    /**
     * Кастомный вспомогательный метод.
     * Так как настройка CORS в WebSocketConfig требует массив строк,
     * а в yml мы храним их как одну строку через запятую, этот метод делает преобразование.
     */
    public String[] websocketAllowedOriginsArray() {
        // Если строка пустая или null, на всякий случай возвращаем "*" разрешить всем
        if (websocketAllowedOrigins == null || websocketAllowedOrigins.isBlank()) {
            return new String[] { "*" };
        }
        // Разбиваем строку по запятой split
        // Убираем пробелы по краям каждого домена trim, чтобы " domain.com " стало "domain.com"
        // Отфильтровываем пустые строки
        // Собираем результат в новый массив строк
        return java.util.Arrays.stream(websocketAllowedOrigins.split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .toArray(String[]::new);
    }
}
