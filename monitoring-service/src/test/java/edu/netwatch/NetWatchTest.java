package edu.netwatch;

import com.fasterxml.jackson.databind.*;
import java.net.URI;
import java.net.http.*;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Supplier;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.ActiveProfiles;

import static java.net.http.HttpRequest.BodyPublishers.*;
import static java.util.concurrent.TimeUnit.SECONDS;
import static org.assertj.core.api.Assertions.*;
import static org.awaitility.Awaitility.await;

@ActiveProfiles("test")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class NetWatchTest {
    static final String REGISTRATION = """
            {"id":"NODE-1","name":"Sensor"}
            """;
    static final String HIGH = """
            {"cpu":93.4,"memory":85,"bytesIn":1,"bytesOut":2,"measuredAt":"2026-01-01T01:00:00Z"}
            """;
    static final String ISSUE = """
            {"type":"GET_STATUS"}
            """;
    static final String DONE = """
            {"status":"DONE"}
            """;
    @Autowired ObjectMapper mapper;
    @LocalServerPort int port;
    final HttpClient client = HttpClient.newHttpClient();
    String base, operator, admin, key;

    @BeforeAll void login() throws Exception {
        base = "http://127.0.0.1:" + port;
        operator = token("operator");
        admin = token("admin");
    }

    String token(String user) throws Exception {
        String credentials = """
                {"username":"%s","password":"test-%s"}
                """.formatted(user, user);
        return "Bearer " + call(200, "POST", "/api/login", null, credentials).path("token").asText();
    }

    @BeforeEach void register() throws Exception {
        key = call(201, "POST", "/api/devices", null, REGISTRATION).get("apiKey").asText();
    }

    @AfterEach void deleteDevice() throws Exception {
        call(204, "DELETE", "/api/devices/NODE-1", admin, null);
        var stats = call(200, "GET", "/api/stats", operator, null);
        assertThat(stats.path("measurements").asInt()).isZero();
        assertThat(stats.path("openAlerts").asInt()).isZero();
        assertThat(stats.path("commands").findValuesAsText("DONE")).containsExactly("0");
    }

    @AfterAll void close() { client.close(); }

    HttpResponse<String> request(String method, String path, String auth, String body) {
        var req = HttpRequest.newBuilder(URI.create(base + path)).timeout(Duration.ofSeconds(10))
                .header("Content-Type", "application/json").method(method, body == null ? noBody() : ofString(body));
        if (auth != null) req.header(auth.startsWith("Bearer ") ? "Authorization" : "X-Device-Key", auth);
        return client.sendAsync(req.build(), HttpResponse.BodyHandlers.ofString()).join();
    }

    JsonNode call(int expected, String method, String path, String auth, String body) throws Exception {
        var response = request(method, path, auth, body);
        assertThat(response.statusCode()).as("%s %s %s", method, path, response.body()).isEqualTo(expected);
        assertThat(response.headers().firstValue("Set-Cookie")).isEmpty();
        if (expected == 204) assertThat(response.body()).isEmpty();
        var result = mapper.readTree(response.body());
        if (expected >= 400) {
            assertThat(result.properties()).hasSize(5);
            assertThat(result.path("status").asInt()).isEqualTo(expected);
        }
        return result;
    }

    @Test void measurementRaisesAlertAndOnlyOneAcknowledgementIsAllowed() throws Exception {
        call(201, "POST", "/api/device/measurements", key, HIGH);
        var alert = call(200, "GET", "/api/alerts", operator, null).get(0);
        assertThat(alert.path("rule").asText()).isEqualTo("CPU_HIGH");
        var path = "/api/alerts/" + alert.get("id") + "/acknowledgement";
        var ack = call(200, "PUT", path, operator, null);
        assertThat(ack.get("acknowledgedBy").asText()).isEqualTo("operator");
        call(409, "PUT", path, admin, null);
        assertThat(call(200, "GET", "/api/alerts", admin, null)).isEmpty();
    }

    @Test void securityAndValidationPrecedeWrites() throws Exception {
        call(409, "POST", "/api/devices", null, REGISTRATION);
        call(401, "POST", "/api/device/measurements", null, "{}");
        call(401, "POST", "/api/device/heartbeat", "wrong", null);
        call(401, "POST", "/api/device/heartbeat", admin, null);
        call(401, "GET", "/api/devices", "Bearer bad", null);
        call(401, "POST", "/api/login", null, """
                {"username":"operator","password":"wrong"}
                """);
        call(403, "DELETE", "/api/devices/NODE-1", operator, null);
        call(404, "GET", "/api/devices/missing", operator, null);
        call(404, "PUT", "/api/alerts/999999/acknowledgement", operator, null);
        call(400, "POST", "/api/device/measurements", key, HIGH.replace("93.4", "-1"));
        call(400, "POST", "/api/device/measurements", key, HIGH.replace("85", "101"));
        call(400, "POST", "/api/device/measurements", key, HIGH.replace(":2,", ":-2,"));
        var response = request("GET", "/api/devices", operator, null);
        assertThat(response.body()).doesNotContain(key, "keyHash");
        assertThat(response.headers().firstValue("X-Response-Time")).isPresent();
        call(200, "GET", "/actuator/metrics", operator, null);
        call(200, "GET", "/actuator/health", admin, null);
    }

    @Test void batchIsAtomicAndHistoryIsNewestFirst() throws Exception {
        String batch = "/api/device/measurements/batch";
        String pair = "{\"measurements\":[" + HIGH + ",%s]}";
        String two = pair.formatted(HIGH.replace("01:00", "02:00"));
        call(400, "POST", batch, key, pair.formatted(HIGH.replace("93.4", "101")));
        call(400, "POST", batch, key, pair.formatted("null"));
        call(400, "POST", batch, key, "{\"measurements\":[" + String.join(",", Collections.nCopies(101, HIGH)) + "]}");
        var before = call(200, "GET", "/api/stats", operator, null);
        assertThat(before.get("measurements").asLong()).isZero();
        assertThat(before.get("openAlerts").asLong()).isZero();
        var saved = call(201, "POST", batch, key, two);
        assertThat(saved).hasSize(2);
        var single = "/api/devices/NODE-1/measurements/" + saved.get(0).get("id");
        assertThat(call(200, "GET", single, operator, null)).isEqualTo(saved.get(0));
        var path = "/api/devices/NODE-1/measurements?from=2026-01-01T01:00:00Z&to=2026-01-01T02:00:00Z";
        assertThat(call(200, "GET", path + "&limit=1", operator, null)).containsExactly(saved.get(1));
        assertThat(call(200, "GET", path, operator, null)).containsExactly(saved.get(1), saved.get(0));
        call(400, "GET", path + "&limit=0", operator, null);
        assertThat(call(200, "GET", "/api/devices/NODE-1", operator, null).get("latest")).isEqualTo(saved.get(1));
    }

    @Test void concurrentUpdatesHaveOneWinner() throws Exception {
        call(201, "POST", "/api/device/measurements", key, HIGH);
        var alertId = call(200, "GET", "/api/alerts", operator, null).get(0).get("id");
        var ack = "/api/alerts/" + alertId + "/acknowledgement";
        race(200, () -> request("PUT", ack, operator, null), () -> request("PUT", ack, admin, null));
        Supplier<HttpResponse<String>> issue = () -> request("POST", "/api/devices/NODE-1/commands", admin, ISSUE);
        race(202, issue, issue);
        var detail = call(200, "GET", "/api/devices/NODE-1", operator, null);
        assertThat(detail.at("/currentCommand/status").asText()).isEqualTo("PENDING");
        var id = detail.at("/currentCommand/id");
        var report = "/api/device/commands/" + id + "/result";
        call(409, "PUT", report, key, DONE);
        var claimed = call(200, "POST", "/api/device/commands/claim", key, null);
        assertThat(claimed.get("status").asText()).isEqualTo("SENT");
        call(204, "POST", "/api/device/commands/claim", key, null);
        call(409, "POST", "/api/devices/NODE-1/commands", admin, ISSUE);
        Supplier<HttpResponse<String>> result = () -> request("PUT", report, key, DONE);
        race(204, result, result);
        call(409, "PUT", report, key, DONE);
        call(202, "POST", "/api/devices/NODE-1/commands", admin, ISSUE);
        var stats = call(200, "GET", "/api/stats", operator, null);
        assertThat(stats.at("/commands/DONE").asInt()).isOne();
        assertThat(stats.at("/commands/PENDING").asInt()).isOne();
    }

    void race(int expected, Supplier<HttpResponse<String>> first, Supplier<HttpResponse<String>> second) {
        var a = CompletableFuture.supplyAsync(first);
        var b = CompletableFuture.supplyAsync(second);
        assertThat(List.of(a.join().statusCode(), b.join().statusCode())).containsExactlyInAnyOrder(expected, 409);
    }

    @Test void silenceRaisesOneAlertButGoodbyeDoesNot() throws Exception {
        String other = call(201, "POST", "/api/devices", null, REGISTRATION.replace("NODE-1", "NODE-2"))
                .get("apiKey").asText();
        call(204, "POST", "/api/device/disconnect", other, null);
        try {
            await().atMost(Duration.ofSeconds(6)).untilAsserted(() -> {
                var alerts = call(200, "GET", "/api/alerts", operator, null);
                assertThat(alerts).hasSize(1);
                assertThat(alerts.at("/0/rule").asText()).isEqualTo("OFFLINE");
            });
            var offline = call(200, "GET", "/api/devices?status=OFFLINE", operator, null);
            assertThat(offline.at("/0/id").asText()).isEqualTo("NODE-1");
            call(204, "POST", "/api/device/heartbeat", key, null);
            var stats = call(200, "GET", "/api/stats", operator, null);
            assertThat(stats.at("/devices/DISCONNECTED").asInt()).isOne();
            assertThat(stats.at("/devices/ONLINE").asInt()).isOne();
            assertThat(stats.get("openAlerts").asInt()).isOne();
        } finally {
            call(204, "DELETE", "/api/devices/NODE-2", admin, null);
        }
    }

    @Test void securedSocketPushesAllThreeEventsWithinOneSecond() throws Exception {
        String url = "ws://127.0.0.1:" + port + "/ws/events";
        var messages = new LinkedBlockingQueue<String>();
        var listener = new WebSocket.Listener() {
            public CompletionStage<?> onText(WebSocket socket, CharSequence text, boolean last) {
                messages.add(text.toString());
                socket.request(1);
                return null;
            }
        };
        for (String suffix : List.of("", "?token=bad")) {
            assertThatThrownBy(() -> client.newWebSocketBuilder().buildAsync(URI.create(url + suffix), listener).join())
                    .hasCauseInstanceOf(WebSocketHandshakeException.class)
                    .satisfies(ex -> assertThat(((WebSocketHandshakeException) ex.getCause()).getResponse().statusCode())
                            .isEqualTo(401));
        }
        var uri = URI.create(url + "?token=" + operator.substring(7));
        var socket = client.newWebSocketBuilder().buildAsync(uri, listener).join();
        try {
            call(201, "POST", "/api/device/measurements", key, HIGH);
            assertThat(messages.poll(1, SECONDS)).contains("ALERT_RAISED", "CPU_HIGH");
            call(202, "POST", "/api/devices/NODE-1/commands", admin, ISSUE);
            var command = call(200, "POST", "/api/device/commands/claim", key, null);
            call(204, "PUT", "/api/device/commands/" + command.get("id") + "/result", key, DONE.replace("DONE", "FAILED"));
            assertThat(messages.poll(1, SECONDS)).contains("COMMAND_DONE", "FAILED");
            call(204, "POST", "/api/device/disconnect", key, null);
            assertThat(messages.poll(1, SECONDS)).contains("DEVICE_STATUS", "DISCONNECTED");
        } finally {
            socket.sendClose(WebSocket.NORMAL_CLOSURE, "done").join();
        }
    }
}
