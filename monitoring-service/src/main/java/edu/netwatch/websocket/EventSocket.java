package edu.netwatch.websocket;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import org.slf4j.*;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.web.socket.*;
import org.springframework.web.socket.handler.TextWebSocketHandler;

@Component
public class EventSocket extends TextWebSocketHandler {
    private static final Logger log = LoggerFactory.getLogger(EventSocket.class);
    private final Set<WebSocketSession> clients = ConcurrentHashMap.newKeySet();
    private final ObjectMapper json;

    public EventSocket(ObjectMapper json) { this.json = json; }

    @Override
    public void afterConnectionEstablished(WebSocketSession session) { clients.add(session); }

    @Override
    public void afterConnectionClosed(WebSocketSession session, CloseStatus status) { clients.remove(session); }

    @Override
    public void handleTransportError(WebSocketSession session, Throwable error) throws IOException {
        clients.remove(session);
        session.close(CloseStatus.SERVER_ERROR);
    }

    // A rolled-back batch or a losing concurrent update must never reach the live page.
    @TransactionalEventListener
    public void send(Events event) throws IOException {
        if (clients.isEmpty()) return;
        var message = new TextMessage(json.writeValueAsString(event));
        for (var session : clients) {
            try {
                synchronized (session) {
                    if (session.isOpen()) session.sendMessage(message);
                    else clients.remove(session);
                }
            } catch (IOException | IllegalStateException ex) {
                clients.remove(session);
                try { session.close(CloseStatus.SERVER_ERROR); }
                catch (IOException ignored) { log.debug("Socket {} already closed", session.getId()); }
            }
        }
    }
}
