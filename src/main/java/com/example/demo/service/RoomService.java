package com.example.demo.service;



import org.springframework.stereotype.Service;
import java.security.SecureRandom;

/**
 * Сервис бизнес-логики для управления комнатами.
 * В данный момент отвечает за генерацию красивых, человекочитаемых и безопасных ID комнат.
 */
@Service // Говорит Спрингу: "Это класс с бизнес-логикой (Сервис). Создай его в единственном экземпляре (Singleton)
public class RoomService {

    // Алфавит для генерации.
    // Используются ТОЛЬКО строчные английские буквы.
    // Это сделано специально: такие ссылки легко диктовать по телефону,
    // и в них нет путаницы между нулем ('0') и буквой ('O'), или единицей ('1') и буквой ('l').
    private static final String CHARS = "abcdefghijklmnopqrstuvwxyz";

    // Обычный java.util.Random предсказуем. Если хакер узнает один сгенерированный ID,
    // он с помощью математики сможет вычислить, какие ID будут сгенерированы следующими,
    // и сможет тайком проникать в чужие приватные комнаты.
    // SecureRandom использует криптографические алгоритмы ОС (например, /dev/urandom в Linux на твоем VPS).
    // Его невозможно предсказать.
    private final SecureRandom random = new SecureRandom();

    /**
     * Генерирует ID комнаты в формате Google Meet: 3 буквы - 4 буквы - 3 буквы.
     * Пример: "abc-defg-hij"
     */
    // Вызываем вспомогательный метод для каждого сегмента и склеиваем их через дефис
    public String generateRoomId() {
        return randomSegment(3) + "-" + randomSegment(4) + "-" + randomSegment(3);
    }

    /**
     * Вспомогательный метод. Генерирует случайную строку заданной длины из нашего алфавита.
     *
     * @param length Желаемая длина строки (например, 3 или 4)
     * @return Случайная строка
     */
    private String randomSegment(int length) {
        // Используем StringBuilder вместо обычного сложения строк (String + String).
        // Это экономит оперативную память, так как в Java обычные строки неизменяемы (immutable),
        // и сложение в цикле каждый раз создавало бы новый объект в памяти.
        StringBuilder sb = new StringBuilder(length);
        // Крутим цикл столько раз, сколько символов нам нужно
        for (int i = 0; i < length; i++) {
            // 1. random.nextInt(26) генерирует случайное число от 0 до 25.
            // 2. CHARS.charAt(...) берет букву под этим номером из нашего алфавита.
            // 3. sb.append(...) добавляет эту букву в конец нашей собираемой строки.
            sb.append(CHARS.charAt(random.nextInt(CHARS.length())));
        }
        // Превращаем собранный StringBuilder обратно в обычную строку и возвращаем
        return sb.toString();
    }
}