package com.example.demo.handler;

import com.example.demo.config.SmkChatProperties;
import com.example.demo.validation.RoomIdValidator;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.TextWebSocketHandler;
import org.springframework.web.socket.handler.ConcurrentWebSocketSessionDecorator;
import java.io.IOException;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
/**
 * Главный обработчик вебсокетов.
 * Отвечает за логику комнат, текстовый чат, передачу статусов (микрофон/камера)
 * и WebRTC-сигналинг.
 */
@Component
public class SignalingHandler extends TextWebSocketHandler {

    private static final Logger log = LoggerFactory.getLogger(SignalingHandler.class);
    // Jackson ObjectMapper для конвертации строк в JSON и обратно
    private final ObjectMapper mapper = new ObjectMapper();
    private final SmkChatProperties props;

    public SignalingHandler(SmkChatProperties props) {
        this.props = props;
    }

    // Хранилища данных в памяти
    // Используется ConcurrentHashMap, так как к этим данным будут одновременно
    // обращаться разные потоки, обрабатывающие запросы разных юзеров.

    // Структура: ID комнаты -> (ID пользователя -> Вебсокет-сессия)
    // Нужна, чтобы знать, кому в комнате отправлять сообщения.
    private final Map<String, Map<String, WebSocketSession>> rooms = new ConcurrentHashMap<>();

    // Структура: ID комнаты -> (ID пользователя -> Информация о пользователе)
    // Хранит состояние (включена ли камера, имя).
    private final Map<String, Map<String, UserInfo>> roomUsers = new ConcurrentHashMap<>();

    // Структура: ID вебсокет-сессии (внутренний ID Spring'а) -> SessionInfo (в какой он комнате и кто он)
    // Позволяет по "голому" сокету быстро понять, от кого пришло сообщение.
    private final Map<String, SessionInfo> sessions = new ConcurrentHashMap<>();

    // Срабатывает, когда фронтенд только что сделал new WebSocket(...)
    @Override
    public void afterConnectionEstablished(WebSocketSession session) {
        log.info("WebSocket connected: {}", session.getId());
    }

    // Главный маршрутизатор роутер входящих сообщений
    @Override
    protected void handleTextMessage(WebSocketSession session, TextMessage message) throws Exception {
        JsonNode json;
        try {
            // Пытаемся прочитать пришедший текст как JSON
            json = mapper.readTree(message.getPayload());
        } catch (Exception e) {
            log.error("Invalid JSON: {}", e.getMessage());
            return;
        }

        // Извлекаем тип сообщения. Если его нет — пустая строка.
        String type = json.has("type") ? json.get("type").asText() : "";

        // Паттерн-матчинг, направляем логику в нужный метод
        switch (type) {
            case "join" -> handleJoin(session, json);
            case "offer" -> forwardSignaling(session, json, "offer");// WebRTC сигналы
            case "answer" -> forwardSignaling(session, json, "answer");// WebRTC сигналы
            case "ice-candidate" -> forwardSignaling(session, json, "ice-candidate");// WebRTC сигналы
            case "chat" -> handleChat(session, json);
            case "media-state" -> handleMediaState(session, json);
            case "ping" -> sendTo(session, mapper.createObjectNode().put("type", "pong"));
            default -> log.warn("Unknown message type: {}", type);
        }
    }

    // Обработка входа пользователя в комнату.
    private void handleJoin(WebSocketSession session, JsonNode json) {
        // Базовая проверка наличия полей
        if (!json.hasNonNull("roomId") || !json.hasNonNull("userId") || !json.hasNonNull("userName")) {
            sendError(session, "BAD_JOIN", "Не хватает полей join");
            return;
        }

        // Нормализация и извлечение данных
        String roomId = RoomIdValidator.normalize(json.get("roomId").asText());
        String userId = json.get("userId").asText().trim();
        String userName = json.get("userName").asText().trim();

        // Валидация по лимитам из SmkChatProperties
        if (!RoomIdValidator.isValid(roomId) || roomId.length() > props.getMaxRoomIdLength()) {
            sendError(session, "BAD_ROOM", "Некорректный код комнаты");
            return;
        }
        if (userId.isEmpty() || userId.length() > props.getMaxUserIdLength()) {
            sendError(session, "BAD_USER", "Некорректный идентификатор");
            return;
        }
        if (userName.isEmpty() || userName.length() > props.getMaxUserNameLength()) {
            sendError(session, "BAD_NAME", "Некорректное имя");
            return;
        }
        // Проверка на переполнение комнаты
        Map<String, UserInfo> usersMap = roomUsers.computeIfAbsent(roomId, k -> new ConcurrentHashMap<>());
        // Если юзер уже есть — значит он переподключается (моргнул интернет)
        boolean rejoin = usersMap.containsKey(userId);

        if (!rejoin && usersMap.size() >= props.getMaxParticipantsPerRoom()) {
            sendError(session, "ROOM_FULL", "Комната переполнена");
            return;
        }
        // Обработка выбивания старой сессии (Reconnect logic)
        Map<String, WebSocketSession> roomSessions = rooms.computeIfAbsent(roomId, k -> new ConcurrentHashMap<>());
        WebSocketSession previous = roomSessions.get(userId);
        if (previous != null && previous.isOpen() && !previous.getId().equals(session.getId())) {
            try {
                // Если юзер зашел с другой вкладки под тем же ID, закрываем его старую вкладку
                previous.close(new CloseStatus(4009, "session replaced"));
            } catch (IOException ignored) {
            }
        }
        // Сохранение новой сессии
        sessions.put(session.getId(), new SessionInfo(roomId, userId, userName));
        // Декоратор защищает от ошибки отправки нескольких сообщений одновременно в один сокет.
        // Буфер 65536 байт (64КБ) и таймаут 10 секунд на отправку.
        WebSocketSession concurrentSession = new ConcurrentWebSocketSessionDecorator(session, 10000, 65536);
        roomSessions.put(userId, concurrentSession);
        // По умолчанию считаем, что при входе микрофон и камера включены (true, true)
        usersMap.put(userId, new UserInfo(userName, true, true));
        //  Сбор информации о тех, кто УЖЕ в комнате, чтобы отправить новичку
        Map<String, UserInfo> users = roomUsers.get(roomId);

        List<Map<String, Object>> existingUsers = new ArrayList<>();
        users.forEach((uid, info) -> {
            if (!uid.equals(userId)) {
                Map<String, Object> u = new HashMap<>();
                u.put("userId", uid);
                u.put("userName", info.name);
                u.put("audio", info.audio);
                u.put("video", info.video);
                existingUsers.add(u);
            }
        });

        ObjectNode response = mapper.createObjectNode();
        response.put("type", "existing-users");
        response.set("users", mapper.valueToTree(existingUsers));
        response.put("userId", userId);
        sendTo(session, response);// Отправляем новичку

        // Если это не переподключение, уведомляем всех остальных, что зашел новый человек
        if (!rejoin) {
            ObjectNode notification = mapper.createObjectNode();
            notification.put("type", "user-joined");
            notification.put("userId", userId);
            notification.put("userName", userName);
            broadcastToRoom(roomId, notification, userId); // Рассылка всем, кроме новичка (userId)
        }

        log.info("[{}] {} ({}) joined. total={} rejoin={}", roomId, userName, userId, users.size(), rejoin);
    }

    // Пересылка WebRTC сигналов (SDP оферы, ответы, ICE кандидаты) между пирами.
    private void forwardSignaling(WebSocketSession session, JsonNode json, String type) {
        SessionInfo info = sessions.get(session.getId());
        if (info == null) {
            log.warn("No session info for {}", session.getId());
            return;
        }
        // Ищем, кому предназначено это сообщение (targetUserId)
        String targetUserId = json.has("targetUserId") ? json.get("targetUserId").asText() : null;
        if (targetUserId == null) {
            log.warn("No targetUserId in {} message", type);
            return;
        }

        Map<String, WebSocketSession> roomSessions = rooms.get(info.roomId);
        if (roomSessions == null) return;

        WebSocketSession targetSession = roomSessions.get(targetUserId);
        if (targetSession == null || !targetSession.isOpen()) {
            log.warn("Target session not found or closed: {}", targetUserId);
            return;
        }

        // Создаем новое сообщение, указывая, от кого оно пришло
        ObjectNode forward = mapper.createObjectNode();
        forward.put("type", type);
        forward.put("userId", info.userId); // ID отправителя
        forward.put("userName", info.userName);

        if (json.has("sdp")) forward.set("sdp", json.get("sdp"));
        if (json.has("candidate")) forward.set("candidate", json.get("candidate"));

        sendTo(targetSession, forward);
    }

    // Обработка текстовых сообщений (Чат)
    private void handleChat(WebSocketSession session, JsonNode json) {
        SessionInfo info = sessions.get(session.getId());
        if (info == null) return;

        String message = json.has("message") ? json.get("message").asText() : "";
        if (message.isBlank()) return;
        // Обрезка сообщения по лимиту (защита от спама огромными текстами)
        int max = props.getMaxChatMessageLength();
        if (message.length() > max) {
            message = message.substring(0, max);
        }

        ObjectNode chatMsg = mapper.createObjectNode();
        chatMsg.put("type", "chat");
        chatMsg.put("userId", info.userId);
        chatMsg.put("userName", info.userName);
        chatMsg.put("message", message);
        chatMsg.put("timestamp", System.currentTimeMillis());

        // Отправляем всем включая отправителя
        broadcastToRoom(info.roomId, chatMsg, null);
    }

    // Обработка включения/выключения микрофона и камеры.
    private void handleMediaState(WebSocketSession session, JsonNode json) {
        SessionInfo info = sessions.get(session.getId());
        if (info == null) return;

        boolean video = json.has("video") && json.get("video").asBoolean();
        boolean audio = json.has("audio") && json.get("audio").asBoolean();

        // Обновляем состояние на сервере
        Map<String, UserInfo> users = roomUsers.get(info.roomId);
        if (users != null) {
            users.put(info.userId, new UserInfo(info.userName, audio, video));
        }
        // Рассылаем всем остальным в комнате, чтобы они обновили иконку микрофона/камеры
        ObjectNode msg = mapper.createObjectNode();
        msg.put("type", "media-state");
        msg.put("userId", info.userId);
        msg.put("video", video);
        msg.put("audio", audio);

        broadcastToRoom(info.roomId, msg, info.userId);
    }


    // Срабатывает при закрытии вебсокета (пользователь закрыл вкладку или пропал интернет).
    @Override
    public void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
        SessionInfo info = sessions.remove(session.getId());
        if (info == null) return;

        log.info("[{}] {} ({}) WS closed. Reason: {}", info.roomId, info.userName, info.userId, status);

        // Если у пользователя моргнул интернет, он мог успеть переподключиться ДО того,
        // как сервер понял, что старое соединение умерло.
        // Здесь мы проверяем: текущий активный сокет для этого юзера - это тот, который сейчас закрывается?
        // Если нет (ID не совпадают), значит юзер уже переподключился (новая сессия), и мы НЕ удаляем его из комнаты.
        Map<String, WebSocketSession> roomSessions = rooms.get(info.roomId);
        if (roomSessions != null) {
            WebSocketSession current = roomSessions.get(info.userId);
            if (current == null || !current.getId().equals(session.getId())) {
                log.info("[{}] Устаревшее закрытие WS для {}, пропускаем удаление из комнаты", info.roomId, info.userId);
                return;
            }
            roomSessions.remove(info.userId);
            // Если комната опустела — удаляем комнату для экономии памяти
            if (roomSessions.isEmpty()) {
                rooms.remove(info.roomId);
                roomUsers.remove(info.roomId);
                log.info("[{}] Room empty, removed", info.roomId);
                return;
            }
        }
        // Удаляем информацию о юзере
        Map<String, UserInfo> users = roomUsers.get(info.roomId);
        if (users != null) {
            users.remove(info.userId);
        }

        // Уведомляем оставшихся, что человек вышел
        ObjectNode notification = mapper.createObjectNode();
        notification.put("type", "user-left");
        notification.put("userId", info.userId);
        notification.put("userName", info.userName);
        broadcastToRoom(info.roomId, notification, null);
    }

    /**
     * Обработка низкоуровневых ошибок сети (Транспортный уровень).
     * Срабатывает, если, например, у клиента резко оборвался интернет
     * или браузер крашнулся, не успев корректно закрыть вебсокет.
     */
    @Override
    public void handleTransportError(WebSocketSession session, Throwable exception) {
        log.error("Transport error for session {}: {}", session.getId(), exception.getMessage());
        // Принудительно закрываем сломанную сессию.
        // Это действие автоматически вызовет метод afterConnectionClosed
        try { session.close(); } catch (IOException ignored) {}
    }

    // Вспомогательный метод для отправки стандартизированных сообщений об ошибках клиенту.
    private void sendError(WebSocketSession session, String code, String message) {
        ObjectNode err = mapper.createObjectNode();
        err.put("type", "error");
        err.put("code", code); // Код ошибки, чтобы фронтенд мог перевести его (например, "ROOM_FULL")
        err.put("message", message);
        sendTo(session, err);
    }

    //Базовый метод отправки JSON-сообщения конкретному пользователю по его сессии.
    private void sendTo(WebSocketSession session, ObjectNode json) {
        // Защита: если сессия уже закрыта (пока мы формировали сообщение), ничего не делаем
        if (session == null || !session.isOpen()) return;
        try {
            // Конвертируем JSON-объект в обычную строку (Сериализация)
            String payload = mapper.writeValueAsString(json);
            // synchronized больше не нужен, так как ConcurrentWebSocketSessionDecorator сам ставит в очередь безопасно
            // Если несколько потоков попытаются сделать session.sendMessage() в "голый" сокет одновременно,
            // Spring выбросит IllegalStateException.
            // Но так как при входе (handleJoin) ты обернул сессию в ConcurrentWebSocketSessionDecorator,
            // этот декоратор сам создает очередь сообщений под капотом. Это очень грамотно и улучшает производительность!
            session.sendMessage(new TextMessage(payload));
        } catch (IOException e) {
            log.error("Send error to {}: {}", session.getId(), e.getMessage());
        }
    }

    /**
     * Рассылка сообщения всем участникам конкретной комнаты.
     * @param roomId ID комнаты
     * @param json Само сообщение
     * @param excludeUserId ID пользователя, которому НЕ нужно отправлять (например, отправителю)
     */
    private void broadcastToRoom(String roomId, ObjectNode json, String excludeUserId) {
        Map<String, WebSocketSession> roomSessions = rooms.get(roomId);
        if (roomSessions == null) return;

        String payload;
        try {
            // Оптимизация: сериализуем JSON в строку ОДИН раз до цикла,
            // а не для каждого пользователя отдельно. Это экономит ресурсы процессора.
            payload = mapper.writeValueAsString(json);
        } catch (IOException e) {
            return;
        }
        // Проходимся по всем пользователям в комнате
        roomSessions.forEach((userId, session) -> {
            // Отправляем только если это не "исключенный" юзер и его сокет жив
            if (!userId.equals(excludeUserId) && session.isOpen()) {
                try {
                    // synchronized убран
                    session.sendMessage(new TextMessage(payload));
                } catch (IOException e) {
                    log.error("Broadcast error to {}: {}", userId, e.getMessage());
                }
            }
        });
    }

    // Внутренние классы
    // Используются только внутри этого хэндлера для хранения состояния в памяти.

    // Хранит базовую информацию о том, кто стоит за этим вебсокетом
    private record SessionInfo(String roomId, String userId, String userName) {}

    // Хранит состояние пользователя для синхронизации UI.
    private record UserInfo(String name, boolean audio, boolean video) {}
}