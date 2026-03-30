package com.example.demo.controller;

import com.example.demo.validation.RoomIdValidator;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;

/**
 * Контроллер страниц (Frontend-роутер на стороне сервера).
 * Отвечает за отдачу HTML-шаблонов пользователю.
 */
@Controller// Не @RestController! @Controller ищет HTML-файлы, а не возвращает JSON.
public class PageController {

    /**
     * Главная страница сайта (smk-chat.com/).
     *
     * @return Возвращает имя файла "index", который Spring найдет в папке templates (index.html).
     */
    @GetMapping("/")
    public String index() {
        return "index";
    }

    /**
     * Страница видеочата в режиме Mesh (P2P - напрямую между браузерами).
     * URL вида: smk-chat.com/room/abc-defg-hij
     *
     * @param roomId Переменная из пути URL.
     * @param model  Объект Spring, в который мы "складываем" данные, чтобы HTML-страница их увидела.
     */
    @GetMapping("/room/{roomId}")
    public String room(@PathVariable String roomId, Model model) {
        // Если кто-то вручную ввел плохой ID (например, со спецсимволами),
        // мы не пускаем его на страницу, а перенаправляем (редирект) на главную.
        if (!RoomIdValidator.isValid(roomId)) {
            return "redirect:/";
        }

        // Мы кладем нормализованный ID комнаты в "корзину" (model).
        // Теперь в HTML-файле (Thymeleaf) мы сможем написать [[${roomId}]]
        // и JavaScript узнает, к какому ID подключаться по вебсокету.
        model.addAttribute("roomId", RoomIdValidator.normalize(roomId));

        // Возвращает файл "room.html" из папки templates.
        return "room";
    }

    /**
     * Страница видеочата в режиме SFU (через мощный сервер LiveKit).
     * URL вида: smk-chat.com/room-lk/abc-defg-hij
     * Тот же roomId, что и у mesh, но другой префикс /room-lk/
     */
    @GetMapping("/room-lk/{roomId}")
    public String roomLiveKit(@PathVariable String roomId, Model model) {
        // Логика проверки точно такая же, как в методе выше.
        if (!RoomIdValidator.isValid(roomId)) {
            return "redirect:/";
        }
        model.addAttribute("roomId", RoomIdValidator.normalize(roomId));

        // Возвращает файл "room-lk.html".
        // Скорее всего, в этом HTML-файле подключена библиотека LiveKit SDK.
        return "room-lk";
    }
}