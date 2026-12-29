# NetWatch

Project 2 for Network Applications. A Java 21 simulator sends readings through nginx to two copies of a Spring Boot 3.5 service. An operator can inspect history, acknowledge alerts and watch events at [localhost/live](https://localhost/live/). Administrators can also send commands and remove devices.

[دليل المناقشة بالعربي حسب الجلسات 5–8](WALKTHROUGH.ar.md)

## Build and start

Use a JDK 21, OpenSSL and nginx. The two Maven wrappers download Maven on first use. Run the following from the repository root in a POSIX shell (macOS, Linux or WSL). On Windows use `mvnw.cmd clean package` inside each project instead.

```sh
(cd monitoring-service && ./mvnw clean package)
(cd device-simulator && ./mvnw clean package)
```

If port 80 is occupied on the host, an optional throwaway Docker shell can run the same commands below with its own loopback, ports and data. This is also convenient for evaluating the project on macOS. The host only publishes HTTPS. Keep the external HTTPS port at 443 so the browser and server agree on the WebSocket origin. In this case, build the jars on the host first, then run all remaining commands inside the shell.

```sh
docker run --rm -it -p 127.0.0.1:443:443 -v "$PWD:/source:ro" alpine:3.24 sh
apk add --no-cache openjdk21-jre-headless nginx openssl curl jq
mkdir /lab && cd /lab
cp -R /source/nginx .
ln -s /source/live /source/monitoring-service /source/device-simulator .
```

### Local credentials and certificate

Use the same environment and working directory for both JVMs. Keep these variables for the lifetime of the database. For a persistent install, save the generated database password in your own password manager and reuse it on restart. Changing the JWT secret invalidates previously issued tokens.

```sh
export JWT_SECRET="$(openssl rand -hex 32)"
export DB_PASSWORD="$(openssl rand -hex 16)"
export OPERATOR_PASSWORD="$(openssl rand -hex 12)"
export ADMIN_PASSWORD="$(openssl rand -hex 12)"
mkdir -p logs
openssl req -x509 -newkey rsa:2048 -nodes -days 30 \
  -keyout nginx/localhost.key -out nginx/localhost.crt -subj /CN=localhost \
  -addext "subjectAltName=DNS:localhost,IP:127.0.0.1"
```

### Start in order

The first JVM owns the H2 file and starts its automatic server. Wait for `Started NetWatch` in each log before starting the next process. Only nginx accepts external clients. Its configuration uses port 80 for the 301 redirect and 443 for HTTPS and WSS. The nginx process needs permission to bind those ports.

```sh
APP=monitoring-service/target/monitoring-service.jar
SIM=device-simulator/target/device-simulator.jar
java -jar "$APP" --server.port=8081 >logs/a.log 2>&1 & A=$!
# Once A is ready
java -jar "$APP" --server.port=8082 >logs/b.log 2>&1 & B=$!
# Once B is ready
nginx -p "$PWD/" -c nginx/nginx.conf -t
nginx -p "$PWD/" -c nginx/nginx.conf
```

For the single-node demo, start only A. Temporarily comment out the upstream line for 8082 and reload nginx with `nginx -p "$PWD/" -c nginx/nginx.conf -s reload`. Restore it when B starts. This also ensures all live events are visible in one browser.

Open **https://localhost/live/** and verify the local self-signed certificate before accepting it. Sign in as `operator` or `admin` using the corresponding environment variable. The page holds the JWT in memory for the handshake and clears its feed on disconnect. The newest 200 events are filterable by type. No web build is required.

### Simulator

```sh
# URL, devices, samples per second per device, duration in seconds, optional ID prefix, optional silence time
java -jar "$SIM" https://localhost 5 1 45 NODE 8
```

This registers NODE-001 through NODE-005. NODE-001 stops all traffic after eight seconds, times out after another 15 seconds plus up to one scan interval, then explicitly disconnects at the end. Omit the last argument for continuous traffic. **Use a fresh prefix for another run** because keys are returned once and never written to disk. The simulator trusts the local certificate via `nginx/localhost.crt` or `NETWATCH_CERT` and keeps hostname verification enabled.

Each device has one virtual thread. All share a single HTTP client. Every five seconds each active device sends a heartbeat and claims any pending command. GET_STATUS prints its counters, and RESTART_SIMULATION resets them. Shutdown sends a final disconnect. A nonzero exit signals request errors.

### Operator walkthrough

The shell examples use curl and jq. Run the simulator in the background or in a second terminal while testing commands. Use a new token after the configured 30-minute lifetime.

```sh
api=https://localhost/api
cert=nginx/localhost.crt
token=$(curl -fsS --cacert "$cert" "$api/login" -H 'Content-Type: application/json' \
  -d "{\"username\":\"admin\",\"password\":\"$ADMIN_PASSWORD\"}" | jq -er .token)
auth="Authorization: Bearer $token"
curl -fsS --cacert "$cert" -H "$auth" "$api/devices?status=ONLINE"
curl -fsS --cacert "$cert" -H "$auth" "$api/devices/NODE-002"
curl -fsS --cacert "$cert" -H "$auth" "$api/devices/NODE-002/commands" \
  -H 'Content-Type: application/json' -d '{"type":"GET_STATUS"}'
curl -fsS --cacert "$cert" -H "$auth" "$api/stats"
curl -fsS --cacert "$cert" -H "$auth" https://localhost/actuator/health
alert=$(curl -fsS --cacert "$cert" -H "$auth" "$api/alerts" | jq -er '.[0].id')
# Run once an alert exists. Expect 200, then 409.
for i in 1 2; do
  curl -si --cacert "$cert" -X PUT -H "$auth" "$api/alerts/$alert/acknowledgement"
done
```

Stop nginx with `nginx -p "$PWD/" -c nginx/nginx.conf -s quit`. Stop B before A using `kill "$B"` and then `kill "$A"`. Skip B if running one instance. The database stays under `./data` unless you used the temporary Docker shell.

## API contract

All JSON requests use `Content-Type: application/json`. Device requests authenticate with `X-Device-Key`. The filter derives the device ID from the key so callers cannot choose a different device in the path. **Staff** means OPERATOR or ADMIN with `Authorization: Bearer <jwt>`. The last column lists application errors for the indicated operations. Malformed JSON returns 400, and unsupported request media types return 415.

| Method | Path | Caller | Success | Errors |
|---|---|---|---|---|
| POST | /api/login | Public | 200 token, expiresAt | 400, 401 |
| POST | /api/devices | Public | 201 id, apiKey + Location | 400, 409 |
| POST | /api/device/heartbeat | Device | 204 | 401 |
| POST | /api/device/measurements | Device | 201 sample + Location | 400, 401 |
| POST | /api/device/measurements/batch | Device | 201 samples + first Location | 400, 401 |
| POST | /api/device/commands/claim | Device | 200 command or 204 | 401 |
| PUT | /api/device/commands/{id}/result | Device | 204 | 400, 401, 409 |
| POST | /api/device/disconnect | Device | 204 | 401 |
| GET | /api/devices?status=ONLINE | Staff | 200 all or filtered | 400, 401 |
| GET | /api/devices/{id} | Staff | 200 device, latest, currentCommand | 401, 404 |
| GET | /api/devices/{id}/measurements?from=…&to=…&limit=… | Staff | 200 newest first | 400, 401, 404 |
| GET | /api/devices/{id}/measurements/{sampleId} | Staff | 200 sample | 400, 401, 404 |
| GET | /api/alerts | Staff | 200 open alerts | 401 |
| PUT | /api/alerts/{id}/acknowledgement | Staff | 200 acknowledged alert | 400, 401, 404, 409 |
| GET | /api/stats | Staff | 200 database counts | 401 |
| POST | /api/devices/{id}/commands | ADMIN | 202 pending command | 400, 401, 403, 404, 409 |
| DELETE | /api/devices/{id} | ADMIN | 204 | 401, 403, 404, 409 |
| GET | /actuator/health, /actuator/metrics | Staff | 200 | 401 |
| GET upgrade | /ws/events?token=… | Staff | 101 Switching Protocols | 401, 403 |

Registration takes `{"id":"NODE-001","name":"Router"}`. IDs contain 1–64 letters, digits, underscores or hyphens. A name is nonblank and at most 100 characters. On success, store the key on the device. The server stores only a SHA-256 digest of the 32 random bytes encoded as a URL-safe key.

A single measurement has this form. A batch wraps 1–100 such objects in `{"measurements":[…]}`. Percentages are inclusive from 0 to 100, byte counts are nonnegative integers, and timestamps are ISO 8601 instants.

```json
{"cpu":93.4,"memory":78,"bytesIn":1024,"bytesOut":512,"measuredAt":"2026-01-01T12:00:00Z"}
```

Both history bounds are required and inclusive. For example, `?from=2026-01-01T00:00:00Z&to=2026-01-02T00:00:00Z&limit=25` returns at most 25 rows. The default and maximum limit are 1,000.

An administrator submits `{"type":"GET_STATUS"}` or `{"type":"RESTART_SIMULATION"}`. Claim uses POST because reading a pending command changes it to SENT. A result is `{"status":"DONE"}` or `{"status":"FAILED"}`. Acknowledgement uses the authenticated username and server time with no body. Repeating either write returns 409. A response from the exception advice or security handlers has the same five fields, for example

```json
{"status":409,"error":"Conflict","message":"Already acknowledged","path":"/api/alerts/8/acknowledgement","timestamp":"2026-01-01T12:00:01Z"}
```

## Storage and concurrency

```mermaid
erDiagram
    DEVICES ||--o{ MEASUREMENTS : reports
    DEVICES ||--o{ ACTIVITIES : owns
    DEVICES {
        varchar id PK
        varchar name
        varchar key_hash UK
        enum status
        timestamp registered_at
        timestamp last_seen
        bigint active_command_id
        bigint version
    }
    MEASUREMENTS {
        bigint id PK
        varchar device_id FK
        timestamp measured_at
        double cpu
        double memory
        bigint bytes_in
        bigint bytes_out
    }
    ACTIVITIES {
        bigint id PK
        varchar device_id FK
        timestamp created_at
        enum rule
        double reading
        varchar acknowledged_by
        timestamp acknowledged_at
        bigint version
        enum command_type
        enum command_status
    }
```

* The third table holds two kinds of rows. Alerts have a rule and optional reading. Commands have a type and status. Both share a device, time and identity. Keeping completed commands makes the DONE and FAILED totals meaningful after another command starts. Both child foreign keys cascade on device deletion.
* `active_command_id` is an application-managed slot. After inserting a command, the service reserves it with one conditional UPDATE where the slot is null. A zero-row update rolls back the insert. Claim changes only PENDING to SENT. A result can change only the matching device's SENT row and releases its slot in the same transaction. This also rejects a late result for an older command.
* Alert acknowledgement checks for an existing acknowledgement. If two transactions read the same open row, Hibernate includes the `@Version` value in the update. Only one version matches. The other write returns 409.
* Validated readings and alerts commit in one transaction. Thresholds are strict, by default CPU > 90 or memory > 85. An OFFLINE alert has a null reading. A scheduled conditional update checks both ONLINE and last-seen time again, so a new heartbeat or intentional goodbye prevents a stale timeout. Alerts stay open until acknowledged.
* `idx_history(device_id, measured_at DESC, id DESC)` locates the device first, then the requested time range in newest-first order. The ID breaks ties at equal timestamps. The query limits the number of returned rows. Its actual scan count is measured below. DB-backed counts include zeroes for empty statuses.
* The service publishes ALERT_RAISED, DEVICE_STATUS and COMMAND_DONE after commit. A browser stays on one JVM once nginx upgrades its connection. Events published on the other JVM are local to that process. Two possible extensions are authenticated peer-to-peer forwarding between nodes or a transactional outbox with a per-node cursor. An outbox would require revisiting the table budget. No cross-node replay is implemented.

## Verification

`cd monitoring-service && ./mvnw verify` runs the fast suite. The rule tests check values below, at and above both thresholds, including memory alone. `@WebMvcTest` covers both controller groups. The random-port integration suite uses real JWTs, device keys, H2, HTTP and WebSocket clients. It verifies invalid batches, history, roles, duplicate and parallel operations, timeout versus disconnect, database cascades, handshake rejection and the three live messages.

### Load measurements, section 5.3

[Simulator output](evidence/load.txt) from one Apple M5 machine, 16 GB host RAM, a single local ARM64 Alpine environment with 10 CPUs and approximately 8 GB available, OpenJDK 21.0.13.1, Spring Boot 3.5.16, H2 2.3.232 and nginx 1.30.9. The simulator, nginx and JVMs shared the same loopback interface. TLS was enabled in every run.

For each row start from an empty **new working directory** with the same jar, use `-Xms256m -Xmx768m`, and set `--server.tomcat.threads.max` to the value shown. Keep min-spare at 5, max-connections at 8192 and accept-count at 100. Start A first, then B only for the two-node run. Both resolve the same relative database path. Use the corresponding one- or two-node nginx upstream and reload before warm-up.

```sh
java -jar "$SIM" https://localhost 10 1 4 WARM
java -jar "$SIM" https://localhost 200 1 60 NODE
```

Replace 200 with the listed device count. Registration finishes before the 60-second window. The simulator staggers sends over each second. Each device schedules 60 samples, 12 heartbeats and 12 command claims. No commands are issued during measurement. The latency percentiles are nearest ranks over the timed HTTP calls, measured client-side. Registration and disconnect totals appear separately in the raw output. The 200-device, 200-thread, one-node baseline is shared by all three comparisons. These runs preceded a change from JWT scopes to the lecture’s roles claim and moving the scheduling annotation to the main class. The timed calls all use device keys. The browser and two-node failover checks were repeated with the final JWT format.

| Experiment | Devices | Threads/node | Nodes | Calls | Calls/s | Errors | p50 ms | p99 ms |
|---|---:|---:|---:|---:|---:|---:|---:|---:|
| 1 | 50 | 200 | 1 | 4,200 | 70 | 0 | 3.02 | 15.98 |
| 1 | 100 | 200 | 1 | 8,400 | 140 | 0 | 1.80 | 15.06 |
| 1, 2, 3 | 200 | 200 | 1 | 16,800 | 280 | 0 | 1.26 | 13.97 |
| 2 | 200 | 10 | 1 | 16,800 | 280 | 0 | 1.02 | 8.21 |
| 3 | 200 | 200 | 2 | 16,800 | 280 | 0 | 1.47 | 42.90 |
| Bonus 4, device FK index only | 100 stored | — | 1 in-memory DB | 1,000 queries | 8,429.1 | 0 | 0.113 | 0.220 |
| Bonus 4, with history index | 100 stored | — | 1 in-memory DB | 1,000 queries | 9,866.1 | 0 | 0.096 | 0.177 |

1. **More devices.** At one sample per second plus two additional requests every five seconds, each device offers 1.4 requests/s. Doubling the population doubled completed requests through 200 devices. Zero errors over 63,000 timed calls means the service kept up with this workload. Its saturation point remains unknown.
2. **Tomcat threads.** Even ten workers sustained 280 requests/s with staggered sends. The measured p99 fell by 5.76 ms. Less scheduling overhead could help, but JVM warm-up and host scheduling also affect the tail. A single run per configuration cannot establish an optimal pool size.
3. **Second instance.** At fixed load there were no additional requests to process. The p99 rose from 13.97 to 42.90 ms. Both JVMs shared the host and the same H2 file. B connects through H2's automatic server on A, adding a network hop to database operations. That is a plausible source of latency. The runs do not isolate it from contention or JVM effects.

### Bonus 4 and FR-11 · History index

Run `./mvnw -Dtest=HistoryIndexExperiment test` in monitoring-service. This explicitly selected JUnit experiment uses a private in-memory H2 database on the same computer, verifies its URL before any DDL and restores the index in a finally block. It uses 100 devices × 1,000 readings, the same device and inclusive range each time, 100 warm-up queries and 1,000 measured queries per variant. Result reuse is disabled. The last two table rows measure JDBC query execution and fetching 25 rows, excluding HTTP and connection setup.

H2 already had a foreign-key index for the device. Adding the time component reduced the reported scan count from 1,001 to 602. The optimizer scanned the matching range in this plan even with a 25-row limit. The measured median improved by 0.017 ms. Both runs fit in memory.

<details>
<summary>H2 EXPLAIN ANALYZE without idx_history</summary>

```sql
SELECT
    "PUBLIC"."MEASUREMENTS"."CPU",
    "PUBLIC"."MEASUREMENTS"."MEMORY",
    "PUBLIC"."MEASUREMENTS"."BYTES_IN",
    "PUBLIC"."MEASUREMENTS"."BYTES_OUT",
    "PUBLIC"."MEASUREMENTS"."ID",
    "PUBLIC"."MEASUREMENTS"."MEASURED_AT",
    "PUBLIC"."MEASUREMENTS"."DEVICE_ID"
FROM "PUBLIC"."MEASUREMENTS"
    /* PUBLIC.FK5LG8JEEOO5II3LJQM2N9US1BO_INDEX_7: DEVICE_ID = 'D42' */
    /* scanCount: 1001 */
WHERE ("DEVICE_ID" = 'D42')
    AND ("MEASURED_AT" BETWEEN TIMESTAMP WITH TIME ZONE '2026-01-01 00:02:00+00' AND TIMESTAMP WITH TIME ZONE '2026-01-01 00:12:00+00')
ORDER BY 6 DESC, 5 DESC
FETCH FIRST 25 ROWS ONLY
```

</details>

<details>
<summary>H2 EXPLAIN ANALYZE with idx_history</summary>

```sql
SELECT
    "PUBLIC"."MEASUREMENTS"."CPU",
    "PUBLIC"."MEASUREMENTS"."MEMORY",
    "PUBLIC"."MEASUREMENTS"."BYTES_IN",
    "PUBLIC"."MEASUREMENTS"."BYTES_OUT",
    "PUBLIC"."MEASUREMENTS"."ID",
    "PUBLIC"."MEASUREMENTS"."MEASURED_AT",
    "PUBLIC"."MEASUREMENTS"."DEVICE_ID"
FROM "PUBLIC"."MEASUREMENTS"
    /* PUBLIC.IDX_HISTORY: DEVICE_ID = 'D42'
        AND MEASURED_AT >= TIMESTAMP WITH TIME ZONE '2026-01-01 00:02:00+00'
        AND MEASURED_AT <= TIMESTAMP WITH TIME ZONE '2026-01-01 00:12:00+00'
     */
    /* scanCount: 602 */
WHERE ("DEVICE_ID" = 'D42')
    AND ("MEASURED_AT" BETWEEN TIMESTAMP WITH TIME ZONE '2026-01-01 00:02:00+00' AND TIMESTAMP WITH TIME ZONE '2026-01-01 00:12:00+00')
ORDER BY 6 DESC, 5 DESC
FETCH FIRST 25 ROWS ONLY
```

</details>

### Proxy, security and observability checks

**NFR-01.** Open [client to nginx](evidence/client-to-nginx.pcap) and [nginx to node A](evidence/nginx-to-service.pcap) in Wireshark. They are two views of one successful login using a disposable local account. On 443 the application bytes are TLS records. On port 8081, decode as HTTP if needed. Frame 3 shows the POST path, forwarded headers and JSON. The plain capture only includes traffic toward the instance, excluding the response JWT. The credentials in this exercise are inactive.

To repeat, capture only the isolated test loopback during one disposable login. Use capture filter `tcp port 443 or tcp dst port 8081` with A as the sole upstream. Export packets separately using display filters `tcp.port == 443` and `tcp.dstport == 8081`. Never use a real account. TLS ends at nginx, and the unencrypted hop stays on this trusted lab host. On a shared or untrusted network, encrypt the upstream connection and verify the service certificate. Keep proxy logs private. The access log uses the path without the query string because the WebSocket handshake carries a token.

**NFR-02.** In [the two-node run](evidence/failover.txt), nginx sent login to 8081 and the following authenticated stats request to 8082. Both returned 200 and both nodes returned identical counts. Each validates the signature, issuer and expiry using the shared secret. Spring Security is stateless. The tests verify the absence of a session cookie.

**NFR-03.** With A and B running, start `java -jar "$SIM" https://localhost 50 1 24 SWITCH` and stop B about ten seconds after launching the simulator. The [observed switch](evidence/failover.txt) had zero client errors across 1,700 timed calls, 50 registrations and 50 disconnects. At 18:42:01 and 18:42:12 UTC, nginx logged upstream statuses `502, 201` and `502, 204` respectively. A connection to B failed before the request was sent, and A accepted it. After one failure nginx skipped B for ten seconds and then tried again on real traffic. These are passive checks. A request already sent when a process dies can still fail. This check kept H2's owner A running.

**NFR-04.** Start A with `--spring.profiles.active=demo` to enable request logging and set the slow threshold to zero. Send the login above with curl's `-i` option. In the same request as the captures, the interceptor logged the forwarded client, the aspect measured the service method and the response included the larger MVC processing time.

```text
18:41:41.372 [0.1-8081-exec-1] RequestTiming  POST /api/login client=127.0.0.1
18:41:41.600 [0.1-8081-exec-1] TimingAspect   Slow LoginService.login(..) elapsed=188.509337ms
HTTP/1.1 200
X-Response-Time: 240.767709ms
```

**NFR-05.** All three 200-device runs achieved 0% client errors at one sample per second. See the section 5.3 table for the thread limits, node counts and latency distributions.
