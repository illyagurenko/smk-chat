package com.example.demo.livekit;

import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.springframework.stereotype.Service;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

/**
 * Сервис для генерации JWT (билетов) для подключения клиентов к медиасерверу LiveKit (SFU).
 * Вся логика авторизации для видео/аудио потоков находится здесь.
 */
@Service// Аннотация говорит Спрингу: "Это класс бизнес-логики, создай его при запуске"
public class LiveKitTokenService {

    // Внедряем наши настройки с ключами
    private final LiveKitProperties props;

    public LiveKitTokenService(LiveKitProperties props) {
        this.props = props;
    }

    /**
     * Главный метод. Генерирует токен для конкретного пользователя в конкретную комнату.
     *
     * Возвращает Optional<String>. Это очень крутой паттерн в Java.
     * Он говорит: "Я могу вернуть строку (токен), а могу вернуть 'ничего' (empty),
     * если LiveKit выключен". Это спасает от ошибки NullPointerException.
     *
     * @param roomId   ID комнаты, куда хочет зайти юзер.
     * @param identity Уникальный ID пользователя (обычно UUID).
     * @param name     Отображаемое имя (никнейм).
     */
    public Optional<String> generateToken(String roomId, String identity, String name) {
        // Проверяем наш Feature Toggle. Если ключей нет - выходим.
        if (!props.isConfigured()) {
            return Optional.empty();
        }
        // Очищаем имя комнаты от спецсимволов для безопасности
        String room = sanitizeRoom(roomId);
        // Создаем криптографический ключ из нашего секретного пароля (apiSecret)
        SecretKey key = Keys.hmacShaKeyFor(props.getApiSecret().getBytes(StandardCharsets.UTF_8));

        // Формируем "Гранты" (Grants) - права доступа для LiveKit.
        // говорим LiveKit-серверу: "Владельцу этого токена разрешено..."
        Map<String, Object> video = new LinkedHashMap<>();
        video.put("room", room);            // ... заходить только в эту конкретную комнату
        video.put("roomJoin", true);        // ... присоединяться к ней
        video.put("canPublish", true);      // ... публиковать свои видео/аудио треки (включать микро/камеру)
        video.put("canSubscribe", true);    // ... скачивать видео/аудио треки других участников (видеть их)

        // Собираем сам JWT (JSON Web Token)
        String token = Jwts.builder()
                .issuer(props.getApiKey())         // Кто выдал токен? (iss) ->  публичный apiKey
                .subject(identity)                 // Кому выдан токен? (sub) -> Уникальный ID юзера
                .claim("name", name != null ? name : "") // Кастомное поле: имя для отображения в UI LiveKit
                .claim("video", video)             // Вшиваем наши права доступа (гранты) в токен

                // Важнейшая часть безопасности: время жизни токена.
                // Токен протухнет ровно через 1 час (3 600 000 миллисекунд).
                // Если злоумышленник украдет этот токен завтра, он не сможет войти в комнату.
                .expiration(new Date(System.currentTimeMillis() + 3600_000L))

                // Подписываем токен нашим секретным ключом.
                // Благодаря этому LiveKit сервер поймет, что токен сделал  бэкенд, а не хакер.
                .signWith(key)

                // Упаковываем всё в строку формата "header.payload.signature" (Base64)
                .compact();
        // Возвращаем успешно созданный токен
        return Optional.of(token);
    }

    /**
     * Утилитарный метод для "очистки" (санитизации) ID комнаты.
     * Защищает сервер LiveKit от невалидных запросов и хакерских инъекций.
     */
    private static String sanitizeRoom(String roomId) {
        // Если ID пустой, кидаем всех в дефолтную комнату "room" (защита от падения)
        if (roomId == null || roomId.isBlank()) {
            return "room";
        }
        // Регулярное выражение: заменяем ВСЁ, кроме английских букв, цифр,
        // подчеркиваний (_) и тире (-) на символ подчеркивания (_).
        // Например: "Моя Комната!@#" превратится в "____Room_____"
        String s = roomId.replaceAll("[^a-zA-Z0-9_-]", "_");
        // Обрезаем строку, если она длиннее 64 символов (чтобы не перегрузить базу/память LiveKit)
        return s.length() > 64 ? s.substring(0, 64) : s;
    }
}
