package edu.netwatch.config;

import edu.netwatch.websocket.EventSocket;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.socket.config.annotation.*;

@Configuration
@EnableWebSocket
public class Sockets implements WebSocketConfigurer {
    private final EventSocket socket;

    public Sockets(EventSocket socket) { this.socket = socket; }

    @Override
    public void registerWebSocketHandlers(WebSocketHandlerRegistry registry) {
        registry.addHandler(socket, "/ws/events");
    }
}
