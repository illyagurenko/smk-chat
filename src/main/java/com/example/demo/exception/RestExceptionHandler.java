package com.example.demo.exception;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Глобальный перехватчик исключений для всех REST-контроллеров.
 * Позволяет централизованно превращать ошибки Java в красивые JSON-ответы для фронтенда.
 */
@RestControllerAdvice// "Советчик" для всех контроллеров. Он перехватывает ошибки, которые вылетают из любого метода
public class RestExceptionHandler {
    /**
     * Обработчик ошибок валидации данных.
     * Срабатывает, когда фронтенд прислал некорректные данные в теле запроса (JSON),
     * которые помечены аннотацией @Valid в контроллере (как мы видели в LiveKitController).
     *
     * @param ex Объект исключения, который содержит список всех нарушенных правил.
     * @return   JSON с детальным описанием того, что именно введено неверно (HTTP 400 Bad Request).
     */
    @ExceptionHandler(MethodArgumentNotValidException.class) // Говорит Спрингу: "Если вылетела ошибка валидации — вызывай этот метод".
    public ResponseEntity<Map<String, Object>> handleValidation(MethodArgumentNotValidException ex) {

        // 1. Берем результат проверки (BindingResult).
        // 2. Получаем список всех ошибок в полях (getFieldErrors).
        // 3. Для каждой ошибки формируем строку вида "названиеПоля: причина".
        // 4. Склеиваем всё в одну длинную строку через точку с запятой.
        // Пример итога: "roomId: не может быть пустым; identity: должен содержать минимум 3 символа"
        String msg = ex.getBindingResult().getFieldErrors().stream()
                .map(fe -> fe.getField() + ": " + fe.getDefaultMessage())
                .collect(Collectors.joining("; "));

        // Создаем тело ответа (JSON)
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("error", "validation");
        body.put("message", msg.isEmpty() ? "Некорректные данные" : msg);

        // Возвращаем HTTP статус 400 (Bad Request - Плохой запрос).
        // Это стандартный ответ, когда ошибка на стороне клиента (фронтенда), приславшего плохие данные.
        return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(body);
    }
}
