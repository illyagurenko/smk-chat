package com.example.demo.controller;



import com.example.demo.service.RoomService;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * REST Контроллер для работы с сущностью "Комната".
 * Отвечает на HTTP-запросы, связанные с управлением комнатами (создание, получение информации и т.д.).
 */
@RestController// Аннотация говорит Спрингу: "Я буду возвращать только данные (обычно JSON), а не HTML-шаблоны".
@RequestMapping("/api")// Все эндпоинты в этом классе будут начинаться с префикса "/api"
public class RoomApiController {
    // Внедряем наш сервис бизнес-логики (генератор красивых ссылок из прошлого файла)
    private final RoomService roomService;

    public RoomApiController(RoomService roomService) {
        this.roomService = roomService;
    }

    /**
     * Эндпоинт для создания новой комнаты.
     * Доступен по URL: POST https://твой-домен.com/api/rooms
     *
     * Почему POST, а не GET?
     * В REST архитектуре принято: GET — это просто чтение данных (например, получить список комнат),
     * а POST — это изменение состояния сервера или создание чего-то нового (в нашем случае — генерация новой сущности).
     */
    @PostMapping("/rooms")
    // Мы вызываем метод из сервиса, который возвращает строку "abc-defg-hij"
    public Map<String, String> createRoom() {
        return Map.of("roomId", roomService.generateRoomId());
    }
}