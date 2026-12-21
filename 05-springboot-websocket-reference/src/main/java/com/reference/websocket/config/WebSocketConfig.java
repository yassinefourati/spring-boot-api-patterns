package com.reference.websocket.config;

import com.reference.websocket.api.ws.SessionRegistry;
import com.reference.websocket.api.ws.StompAuthChannelInterceptor;
import com.reference.websocket.api.ws.StompErrorHandler;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.messaging.simp.config.ChannelRegistration;
import org.springframework.messaging.simp.config.MessageBrokerRegistry;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;
import org.springframework.web.socket.config.annotation.*;

/**
 * STOMP over WebSocket (with SockJS fallback).
 *
 *   Handshake:  /ws            (SockJS)   — raw WebSocket clients use /ws/websocket
 *   Send:       /app/**        → @MessageMapping methods in ChatController
 *   Subscribe:  /topic/**      broadcast, /user/queue/** per-user
 *
 * Auth: the HTTP handshake is anonymous; the STOMP CONNECT frame must carry
 * "Authorization: Bearer <jwt>" (see StompAuthChannelInterceptor).
 *
 * Scaling: enableSimpleBroker keeps subscriptions in memory (one instance). For several
 * instances, replace it with enableStompBrokerRelay(...) pointing at RabbitMQ's STOMP plugin.
 */
@Configuration
@EnableWebSocketMessageBroker
public class WebSocketConfig implements WebSocketMessageBrokerConfigurer {

    private final StompAuthChannelInterceptor authInterceptor;
    private final SessionRegistry sessionRegistry;
    private final String[] allowedOrigins;
    private final int maxMessageBytes;

    public WebSocketConfig(StompAuthChannelInterceptor authInterceptor, SessionRegistry sessionRegistry,
                           @Value("${app.websocket.allowed-origin-patterns}") String[] allowedOrigins,
                           @Value("${app.websocket.max-message-bytes:16384}") int maxMessageBytes) {
        this.authInterceptor = authInterceptor;
        this.sessionRegistry = sessionRegistry;
        this.allowedOrigins = allowedOrigins;
        this.maxMessageBytes = maxMessageBytes;
    }

    @Override
    public void registerStompEndpoints(StompEndpointRegistry registry) {
        registry.setErrorHandler(new StompErrorHandler());
        registry.addEndpoint("/ws")
            .setAllowedOriginPatterns(allowedOrigins)
            .withSockJS()
            .setDisconnectDelay(5_000);
    }

    @Override
    public void configureMessageBroker(MessageBrokerRegistry registry) {
        registry.setApplicationDestinationPrefixes("/app");
        registry.setUserDestinationPrefix("/user");
        ThreadPoolTaskScheduler heartbeat = new ThreadPoolTaskScheduler();
        heartbeat.setPoolSize(1);
        heartbeat.setThreadNamePrefix("ws-heartbeat-");
        heartbeat.initialize();
        registry.enableSimpleBroker("/topic", "/queue")
            .setHeartbeatValue(new long[]{10_000, 10_000})   // detect dead connections within ~20s
            .setTaskScheduler(heartbeat);
    }

    @Override
    public void configureClientInboundChannel(ChannelRegistration registration) {
        registration.interceptors(authInterceptor);
    }

    @Override
    public void configureWebSocketTransport(WebSocketTransportRegistration registration) {
        registration.setMessageSizeLimit(maxMessageBytes)
            .setSendBufferSizeLimit(512 * 1024)
            .setSendTimeLimit(15_000)
            .setTimeToFirstMessage(30_000)       // close sockets that never send CONNECT
            .addDecoratorFactory(sessionRegistry);
    }
}
