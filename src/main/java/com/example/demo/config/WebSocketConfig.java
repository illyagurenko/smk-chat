package com.example.demo.config;

import com.example.demo.handler.SignalingHandler;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.socket.config.annotation.EnableWebSocket;
import org.springframework.web.socket.config.annotation.WebSocketConfigurer;
import org.springframework.web.socket.config.annotation.WebSocketHandlerRegistry;
import org.springframework.web.socket.server.standard.ServletServerContainerFactoryBean;


/**
 * Конфигурационный класс для настройки WebSockets в Spring Boot.
 * Здесь мы указываем, по какому URL будут доступны наши вебсокеты,
 * кто их будет обрабатывать и базовые настройки самого сервера вебсокетов.
 */
@Configuration // Спринг при запуске прочитает этот класс
@EnableWebSocket // Включает поддержку сырых вебсокетов (не STOMP/SockJS, а обычных)
public class WebSocketConfig implements WebSocketConfigurer {

    // Класс, который содержит логику (что делать, когда пришло сообщение, кто-то отключился и т.д.)
    private final SignalingHandler signalingHandler;
    // Класс с кастомными настройками из файла application.yml (например, разрешенные домены)
    private final SmkChatProperties smkChatProperties;


    // Конструктор. Spring Boot автоматически внедрит (DI) сюда нужные объекты
    // при создании этого конфигурационного класса.
    public WebSocketConfig(SignalingHandler signalingHandler, SmkChatProperties smkChatProperties) {
        this.signalingHandler = signalingHandler;
        this.smkChatProperties = smkChatProperties;
    }

    // Основной метод настройки путей вебсокета.
    @Override
    public void registerWebSocketHandlers(WebSocketHandlerRegistry registry) {
        // 1. Привязываем наш обработчик (signalingHandler) к URL-адресу "/ws/signaling"
        // Теперь фронтенд должен подключаться так: new WebSocket("wss://smk-chat.ru/ws/signaling")
        registry.addHandler(signalingHandler, "/ws/signaling")
                // 2. Настройка CORS (Cross-Origin Resource Sharing).
                // Это защита браузера. Без этой строки браузер запретит фронтенду с сайта
                // подключаться к бэкенду, если они работают на разных портах или поддоменах.
                // smkChatProperties берет разрешенные домены из конфига.
                .setAllowedOrigins(smkChatProperties.websocketAllowedOriginsArray());
    }

    @Bean// Spring создаст этот объект и положит в свой контекст для использования.
    public ServletServerContainerFactoryBean createWebSocketContainer() {
        ServletServerContainerFactoryBean container = new ServletServerContainerFactoryBean();
        // Увеличиваем максимальный размер текстового сообщения до 256 КБ (по умолчанию обычно 8 КБ).
        // Это очень важно! Если по вебсокету будут передаваться длинные JSON (например, история чата
        // или SDP-пакеты WebRTC), стандартный лимит разорвет соединение с ошибкой.
        container.setMaxTextMessageBufferSize(256 * 1024);
        // То же самое для бинарных данных (файлы, картинки), если вдруг они будут передаваться
        container.setMaxBinaryMessageBufferSize(256 * 1024);
        // Максимальное время простоя сессии (Idle Timeout).
        // Если клиент и сервер молчат 300 000 миллисекунд (5 минут), сервер принудительно закроет соединение.
        // Это защищает сервер от "зомби-подключений", когда у клиента пропал интернет, а сервер думает, что он еще тут.
        container.setMaxSessionIdleTimeout(300000L);
        return container;
    }
}
