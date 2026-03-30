package com.example.demo.validation;

import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Утилитарный класс для валидации и нормализации ID комнат.
 *  final, чтобы его нельзя было наследовать.
 */
public final class RoomIdValidator {

    /**
     * Регулярное выражение (Regex):
     * ^ - начало строки
     * [a-z0-9\\-] - разрешены только строчные латинские буквы, цифры и дефис
     * {1,64} - длина строки от 1 до 64 символов
     * $ - конец строки
     */
    private static final Pattern PATTERN = Pattern.compile("^[a-z0-9\\-]{1,64}$");

    /**
     * Приватный конструктор.
     * Это стандартный паттерн для утилит: мы запрещаем создавать объекты
     * этого класса через "new RoomIdValidator()", так как все методы здесь статические.
     */
    private RoomIdValidator() {}

    /**
     * Превращает "сырой" ввод пользователя в системный ключ.
     * 1. Убирает лишние пробелы по краям (trim).
     * 2. Приводит всё к нижнему регистру (toLowerCase).
     *
     * Использование Locale.ROOT гарантирует, что регистр будет обработан
     * одинаково на любом сервере (в Турции, России или США), игнорируя локальные правила языка.
     */
    public static String normalize(String roomId) {
        if (roomId == null) {
            return "";
        }
        return roomId.trim().toLowerCase(Locale.ROOT);
    }
    /**
     * Проверяет, соответствует ли ID комнаты нашим правилам безопасности.
     *
     * @param roomId ID комнаты для проверки
     * @return true, если ID корректен и безопасен для использования
     */
    public static boolean isValid(String roomId) {
        if (roomId == null) {
            return false;
        }
        // Сначала нормализуем, потом проверяем регулярным выражением
        String n = normalize(roomId);
        // ID не должен быть пустым и должен строго соответствовать паттерну PATTERN
        return !n.isEmpty() && PATTERN.matcher(n).matches();
    }
}
