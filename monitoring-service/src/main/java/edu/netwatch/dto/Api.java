package edu.netwatch.dto;

import edu.netwatch.model.*;
import edu.netwatch.model.Activity.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.time.Instant;
import java.util.List;
import java.util.Map;

public final class Api {
    private Api() {}

    public record Login(@NotBlank @Size(max=64) String username, @NotBlank @Size(max=72) String password) {}
    public record Token(String token, Instant expiresAt) {}
    public record Registration(@NotBlank @Pattern(regexp="[A-Za-z0-9_-]{1,64}") String id,
                               @NotBlank @Size(max=100) String name) {}
    public record Registered(String id, String apiKey) {}

    public record Reading(@NotNull @DecimalMin("0") @DecimalMax("100") Double cpu,
                          @NotNull @DecimalMin("0") @DecimalMax("100") Double memory,
                          @NotNull @PositiveOrZero Long bytesIn, @NotNull @PositiveOrZero Long bytesOut,
                          @NotNull Instant measuredAt) {}
    public record Batch(@NotEmpty List<@Valid @NotNull Reading> measurements) {}
    public record Sample(long id, double cpu, double memory, long bytesIn, long bytesOut, Instant measuredAt) {
        public Sample(Measurement m) { this(m.id, m.cpu, m.memory, m.bytesIn, m.bytesOut, m.measuredAt); }
    }
    public record Issue(@NotNull CommandType type) {}
    public enum Result { DONE, FAILED }
    public record Report(@NotNull Result status) {}
    public record Command(long id, CommandType type, State status) {
        public Command(Activity row) { this(row.id, row.commandType, row.commandStatus); }
    }
    public record Summary(String id, String name, Device.Status status, Instant registeredAt, Instant lastSeen) {
        public Summary(Device d) { this(d.getId(), d.name, d.status, d.registeredAt, d.lastSeen); }
    }
    public record Detail(Summary device, Sample latest, Command currentCommand) {}
    public record Alert(long id, String deviceId, Rule rule, Double value, Instant raisedAt,
                        String acknowledgedBy, Instant acknowledgedAt) {
        public Alert(Activity a) {
            this(a.id, a.device.getId(), a.rule, a.reading, a.createdAt, a.acknowledgedBy, a.acknowledgedAt);
        }
    }
    public record Stats(Map<Device.Status, Long> devices, long measurements, long openAlerts, Map<State, Long> commands) {}
}
