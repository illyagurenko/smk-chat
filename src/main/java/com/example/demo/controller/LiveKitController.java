package com.example.demo.controller;

import com.example.demo.dto.LiveKitTokenRequest;
import com.example.demo.livekit.LiveKitProperties;
import com.example.demo.livekit.LiveKitTokenService;
import com.example.demo.validation.RoomIdValidator;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

/**
 * REST Контроллер: Обрабатывает HTTP-запросы от клиентов (браузеров)
 * для выдачи "билетов" (JWT токенов) на вход в видеочат LiveKit (режим SFU).
 */
@RestController// Говорит Спрингу: "Этот класс будет обрабатывать REST-запросы и возвращать данные (JSON), а не HTML-страницы"
@RequestMapping("/api/livekit")// Базовый URL для всех методов в этом классе (все они будут начинаться с /api/livekit)
public class LiveKitController {

    // Внедряем настройки (чтобы получить URL LiveKit'а)
    private final LiveKitProperties props;
    // Внедряем сервис, который умеет генерировать токены
    private final LiveKitTokenService tokenService;

    // Конструктор для Dependency Injection (Спринг сам подставит нужные объекты)
    public LiveKitController(LiveKitProperties props, LiveKitTokenService tokenService) {
        this.props = props;
        this.tokenService = tokenService;
    }

    /**
     * Эндпоинт для запроса токена.
     * Доступен по URL: POST /api/livekit/token
     *
     * @param body Входящий JSON от фронтенда (например: {"roomId": "room1", "identity": "user123", "name": "Иван"})
     *             Аннотация @Valid говорит Спрингу: "Прежде чем выполнять код, проверь этот объект
     *             (там внутри DTO могут стоять проверки вроде @NotBlank или @Size)".
     * @return     JSON с ответом: либо токен + URL (HTTP 200 OK), либо сообщение об отключенном LiveKit (HTTP 503).
     */
    @PostMapping("/token")
    public ResponseEntity<Map<String, Object>> token(@Valid @RequestBody LiveKitTokenRequest body) {
        // Очистка и нормализация входных данных
        // Убираем лишние пробелы по краям имени (если пользователь случайно нажал пробел)
        String name = body.name() != null ? body.name().trim() : "";

        // Нормализуем ID комнаты (например, приводим к нижнему регистру, убираем спецсимволы —
        // логика скрыта в RoomIdValidator)
        String roomId = RoomIdValidator.normalize(body.roomId());

        // Пытаемся сгенерировать токен
        // Передаем очищенные данные в наш TokenService
        Optional<String> token = tokenService.generateToken(roomId, body.identity().trim(), name);

        // ПРОВЕРКА GRACEFUL DEGRADATION (Мягкой деградации)
        // Если TokenService вернул "ничего" (Optional.empty), значит в application.yml
        // не прописаны ключи от LiveKit.
        if (token.isEmpty()) {
            // Создаем словарь с ответом-ошибкой.
            // Используем LinkedHashMap, чтобы ключи в JSON сохранились в том порядке,
            // в котором мы их добавляем (это красиво и удобно для отладки).
            Map<String, Object> off = new LinkedHashMap<>();
            off.put("livekitEnabled", false);
            off.put("message", "LiveKit не настроен: задайте livekit.api-key и livekit.api-secret в application.yaml");

            // Возвращаем HTTP статус 503 (Service Unavailable - Сервис недоступен).
            // Фронтенд поймает 503 ошибку в fetch/axios и поймет: "Ага, надо переключаться на P2P (Mesh)".
            return ResponseEntity.status(503).body(off);
        }

        // Если токен сгенерировался, собираем ответ для фронтенда
        Map<String, Object> ok = new LinkedHashMap<>();
        // Фронтенду нужен WebSocket URL самого сервера LiveKit (например, wss://livekit.smk-chat.com),
        // чтобы клиентская библиотека (livekit-client) знала, куда подключаться.
        ok.put("livekitEnabled", true);

        ok.put("url", props.getUrl());
        // Отдаем сам сгенерированный JWT "билет"
        ok.put("token", token.get());
        // Возвращаем HTTP 200 OK с нашим JSON-объектом
        return ResponseEntity.ok(ok);
    }
}
