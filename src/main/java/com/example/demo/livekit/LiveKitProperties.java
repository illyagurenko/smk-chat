package com.example.demo.livekit;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * Класс настроек для подключения к медиасерверу LiveKit.
 * Считывает параметры из application.yml, начинающиеся с "livekit."
 *
 *  Если ключи (api-key/api-secret) не указаны в конфиге,
 * приложение автоматически понимает, что режим SFU (LiveKit) отключён,
 * и должно использовать только Mesh (P2P) сигналинг из SignalingHandler.
 */
@Component // Регистрируем класс как Bean, чтобы Spring мог им управлять
@ConfigurationProperties(prefix = "livekit") // Ищем в конфиге livekit.url, livekit.api-key, livekit.api-secret
@Getter
@Setter
public class LiveKitProperties {

    /**
     * WebSocket URL самого сервера LiveKit.
     * По умолчанию: локальный сервер (удобно для разработки).
     * В продакшене в application.yml будет что-то вроде wss://livekit.smk-chat.com
     */
    private String url = "ws://localhost:7880";
    /**
     * API Ключ (Публичный идентификатор проекта в LiveKit).
     * По умолчанию пустой. Это значит, что "из коробки" LiveKit выключен.
     */
    private String apiKey = "";
    /**
     * API Секрет (Приватный ключ для генерации JWT токенов).
     *  Этот ключ никогда не должен попасть на фронтенд!
     * Он нужен бэкенду, чтобы подписывать токены, подтверждая, что юзеру можно войти в комнату.
     */
    private String apiSecret = "";

    /**
     * Вспомогательный метод (Feature Toggle / Флаг состояния).
     *
     * @return true, если ключи настроены в application.yml.
     *         false, если ключи пустые (значит LiveKit сервер не поднят или не настроен).
     *
     * Этот метод будет использоваться в контроллерах и сервисах, чтобы понять,
     * отдавать ли клиенту токен от LiveKit, или вернуть ошибку 503 (Service Unavailable),
     * заставляя фронтенд переключиться на резервный P2P (Mesh) режим.
     */
    public boolean isConfigured() {
        return apiKey != null && !apiKey.isBlank() && apiSecret != null && !apiSecret.isBlank();
    }

}
