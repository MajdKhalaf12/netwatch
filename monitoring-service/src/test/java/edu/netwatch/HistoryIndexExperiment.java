package edu.netwatch;

import java.sql.*;
import java.util.Arrays;
import java.util.Locale;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import static org.assertj.core.api.Assertions.assertThat;

// Explicitly selected with -Dtest=HistoryIndexExperiment. Only runs on its own in-memory database.
@ActiveProfiles("test")
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:history;OPTIMIZE_REUSE_RESULTS=FALSE",
        "netwatch.scan-interval=1h"
})
class HistoryIndexExperiment {
    private static final String HISTORY = """
            SELECT * FROM measurements
            WHERE device_id='D42' AND measured_at BETWEEN
              TIMESTAMP WITH TIME ZONE '2026-01-01 00:02:00+00' AND TIMESTAMP WITH TIME ZONE '2026-01-01 00:12:00+00'
            ORDER BY measured_at DESC, id DESC FETCH FIRST 25 ROWS ONLY
            """;
    private static final String INDEX = "CREATE INDEX idx_history ON measurements(device_id, measured_at DESC, id DESC)";

    @Test void compare(@Autowired DataSource source) throws SQLException {
        try (Connection connection = source.getConnection(); Statement sql = connection.createStatement()) {
            assertThat(connection.getMetaData().getURL()).isEqualTo("jdbc:h2:mem:history");
            sql.executeUpdate("""
                    INSERT INTO devices(id, name, key_hash, status, registered_at, last_seen, version)
                    SELECT 'D'||x, 'sensor', 'hash'||x, 'DISCONNECTED', NOW(), NOW(), 0 FROM system_range(1,100)
                    """);
            int inserted = sql.executeUpdate("""
                    INSERT INTO measurements(device_id, measured_at, cpu, memory, bytes_in, bytes_out)
                    SELECT 'D'||d.x, DATEADD('SECOND', t.x, TIMESTAMP WITH TIME ZONE '2026-01-01 00:00:00+00'),
                           42, 55, 100, 200 FROM system_range(1,100) d CROSS JOIN system_range(1,1000) t
                    """);
            assertThat(inserted).isEqualTo(100_000);
            sql.execute("ANALYZE");
            sql.execute("DROP INDEX idx_history");
            try {
                time(connection, "without");
            } finally {
                sql.execute(INDEX);
            }
            time(connection, "with");
        }
    }

    private void time(Connection connection, String label) throws SQLException {
        try (Statement sql = connection.createStatement(); ResultSet plan = sql.executeQuery("EXPLAIN ANALYZE " + HISTORY)) {
            plan.next();
            System.out.println(plan.getString(1));
        }
        long[] times = new long[1000];
        try (PreparedStatement query = connection.prepareStatement(HISTORY)) {
            for (int i = -100; i < times.length; i++) {
                long start = System.nanoTime();
                int count = 0;
                try (ResultSet rows = query.executeQuery()) {
                    while (rows.next()) {
                        rows.getLong("id");
                        count++;
                    }
                }
                long elapsed = System.nanoTime() - start;
                assertThat(count).isEqualTo(25);
                if (i >= 0) times[i] = elapsed;
            }
        }
        Arrays.sort(times);
        System.out.printf(Locale.ROOT, "%s index: queries/s=%.1f p50=%.3fms p99=%.3fms%n",
                label, 1e12 / Arrays.stream(times).sum(), times[499] / 1e6, times[989] / 1e6);
    }
}
