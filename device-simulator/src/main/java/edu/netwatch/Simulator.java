package edu.netwatch;

import com.google.gson.*;
import java.io.IOException;
import java.net.URI;
import java.net.http.*;
import java.nio.file.*;
import java.security.KeyStore;
import java.security.cert.CertificateFactory;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import javax.net.ssl.*;

import static java.net.http.HttpRequest.BodyPublishers.*;
import static java.util.concurrent.TimeUnit.*;

public class Simulator {
    private static final Gson JSON = new Gson();
    private final HttpClient client;
    private final URI server;
    private final int count, seconds, silentAfter;
    private final long period;
    private final String prefix;
    private final CountDownLatch ready, go = new CountDownLatch(1);
    private final Stats setup = new Stats(), run = new Stats(), shutdown = new Stats();
    private volatile boolean stopping;
    private long start;

    public static void main(String[] args) throws Exception {
        if (args.length < 4 || args.length > 6) {
            throw new IllegalArgumentException("Usage: <url> <devices> <samples/sec> <seconds> [prefix] [silentAfterSec]");
        }
        new Simulator(args).simulate();
    }

    Simulator(String[] args) throws Exception {
        server = URI.create(args[0]);
        count = Integer.parseInt(args[1]);
        double rate = Double.parseDouble(args[2]);
        period = Math.round(1_000_000_000.0 / rate);
        seconds = Integer.parseInt(args[3]);
        prefix = args.length >= 5 ? args[4] : "NODE";
        silentAfter = args.length == 6 ? Integer.parseInt(args[5]) : -1;
        if (!Set.of("https", "http").contains(server.getScheme()) || server.getHost() == null ||
                count <= 0 || !(rate > 0) || period < 1 || seconds <= 0 || !prefix.matches("[A-Za-z0-9_-]{1,50}") ||
                silentAfter < -1 || silentAfter >= seconds) {
            throw new IllegalArgumentException("Check server URL, device count, rate, seconds, prefix and silence time");
        }
        ready = new CountDownLatch(count);
        var builder = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).connectTimeout(Duration.ofSeconds(5));
        var cert = Path.of(System.getenv().getOrDefault("NETWATCH_CERT", "nginx/localhost.crt"));
        if (server.getScheme().equals("https") && Files.exists(cert)) builder.sslContext(trust(cert));
        client = builder.build();
    }

    private static SSLContext trust(Path cert) throws Exception {
        var store = KeyStore.getInstance(KeyStore.getDefaultType());
        store.load(null);
        try (var input = Files.newInputStream(cert)) {
            store.setCertificateEntry("nginx", CertificateFactory.getInstance("X.509").generateCertificate(input));
        }
        var tm = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
        tm.init(store);
        var ssl = SSLContext.getInstance("TLS");
        ssl.init(null, tm.getTrustManagers(), null);
        return ssl;
    }

    private void simulate() throws InterruptedException {
        List<Thread> devices = new ArrayList<>();
        for (int i = 1; i <= count; i++) {
            int number = i;
            devices.add(Thread.startVirtualThread(() -> device(number)));
        }
        var hook = new Thread(() -> {
            stopping = true;
            go.countDown();
            try {
                for (var thread : devices) thread.join();
            } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
        });
        Runtime.getRuntime().addShutdownHook(hook);
        ready.await();
        setup.print("registration", 0);
        start = System.nanoTime();
        go.countDown();
        for (var thread : devices) thread.join();
        Runtime.getRuntime().removeShutdownHook(hook);
        client.close();
        run.print("window", seconds);
        shutdown.print("disconnect", 0);
        if (setup.errors.get() + run.errors.get() + shutdown.errors.get() > 0) System.exit(1);
    }

    private void device(int number) {
        String id = "%s-%03d".formatted(prefix, number);
        var random = new Random(number);
        String key = null;
        try {
            try {
                var response = send(setup, "POST", "/devices", null, Map.of("id", id, "name", "Sensor " + number), 201);
                if (response == null) return;
                key = response.get("apiKey").getAsString();
            } finally {
                ready.countDown();
            }
            go.await();
            long end = start + SECONDS.toNanos(seconds);
            long next = start + Math.min(period, SECONDS.toNanos(1)) * (number - 1) / count;
            long heartbeat = next;
            long bytesIn = 0, bytesOut = 0;
            while (!stopping && System.nanoTime() < end) {
                long now = System.nanoTime();
                if (number == 1 && silentAfter >= 0 && now - start >= SECONDS.toNanos(silentAfter)) {
                    MILLISECONDS.sleep(100);
                    continue;
                }
                if (now >= next && next < end) {
                    bytesIn += random.nextInt(10000);
                    bytesOut += random.nextInt(10000);
                    send(run, "POST", "/device/measurements", key, Map.of(
                            "cpu", random.nextInt(1001) / 10.0, "memory", random.nextInt(1001) / 10.0,
                            "bytesIn", bytesIn, "bytesOut", bytesOut, "measuredAt", Instant.now().toString()), 201);
                    next += period;
                }
                if (now >= heartbeat && heartbeat < end) {
                    send(run, "POST", "/device/heartbeat", key, null, 204);
                    var command = send(run, "POST", "/device/commands/claim", key, null, 200, 204);
                    if (command != null) {
                        String type = command.get("type").getAsString();
                        String result = "DONE";
                        switch (type) {
                            case "RESTART_SIMULATION" -> { bytesIn = 0; bytesOut = 0; }
                            case "GET_STATUS" -> System.out.printf("%s ONLINE in=%d out=%d%n", id, bytesIn, bytesOut);
                            default -> result = "FAILED";
                        }
                        send(run, "PUT", "/device/commands/" + command.get("id").getAsLong() + "/result",
                                key, Map.of("status", result), 204);
                    }
                    heartbeat += SECONDS.toNanos(5);
                }
                long wait = Math.min(end, Math.min(next, heartbeat)) - System.nanoTime();
                if (wait > 0) NANOSECONDS.sleep(Math.min(wait, MILLISECONDS.toNanos(200)));
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (RuntimeException e) {
            run.fail("Invalid response for " + id);
        } finally {
            if (key != null) {
                try { send(shutdown, "POST", "/device/disconnect", key, null, 204); }
                catch (InterruptedException e) { Thread.currentThread().interrupt(); }
            }
        }
    }

    private JsonObject send(Stats stats, String method, String path, String key, Object body, int... expected)
            throws InterruptedException {
        var request = HttpRequest.newBuilder(server.resolve("/api" + path)).timeout(Duration.ofSeconds(10))
                .method(method, body == null ? noBody() : ofString(JSON.toJson(body)));
        if (body != null) request.header("Content-Type", "application/json");
        if (key != null) request.header("X-Device-Key", key);
        long before = System.nanoTime();
        try {
            var response = client.send(request.build(), HttpResponse.BodyHandlers.ofString());
            for (int status : expected) {
                if (response.statusCode() == status) {
                    return response.body().isBlank() ? null : JsonParser.parseString(response.body()).getAsJsonObject();
                }
            }
            stats.fail(path + " HTTP " + response.statusCode());
        } catch (IOException e) {
            stats.fail(path + " " + e.getClass().getSimpleName());
        } finally {
            stats.times.add(System.nanoTime() - before);
        }
        return null;
    }

    static class Stats {
        final Queue<Long> times = new ConcurrentLinkedQueue<>();
        final AtomicInteger errors = new AtomicInteger();

        void fail(String reason) {
            if (errors.incrementAndGet() <= 5) System.err.println(reason);
        }

        void print(String phase, int seconds) {
            long[] sorted = times.stream().mapToLong(Long::longValue).sorted().toArray();
            System.out.printf(Locale.ROOT, "%s requests=%d errors=%d", phase, sorted.length, errors.get());
            if (seconds > 0 && sorted.length > 0) {
                System.out.printf(Locale.ROOT, " rps=%.2f p50=%.2fms p99=%.2fms", sorted.length / (double) seconds,
                        percentile(sorted, 0.50), percentile(sorted, 0.99));
            }
            System.out.println();
        }

        static double percentile(long[] sorted, double fraction) {
            return sorted[(int) Math.ceil(sorted.length * fraction) - 1] / 1_000_000.0;
        }
    }
}
