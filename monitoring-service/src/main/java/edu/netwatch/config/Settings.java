package edu.netwatch.config;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.hibernate.validator.constraints.time.DurationMin;
import org.springframework.validation.annotation.Validated;

@Validated
@ConfigurationProperties("netwatch")
public record Settings(
        @NotNull @DurationMin(seconds = 1) Duration heartbeatTimeout,
        @NotNull @DurationMin(millis = 1) Duration scanInterval,
        @Min(0) @Max(100) int cpuLimit,
        @Min(0) @Max(100) int memoryLimit,
        @Min(1) @Max(100) int batchLimit,
        @Positive int historyLimit,
        @PositiveOrZero long slowMs,
        @NotBlank @Size(min = 32) String jwtSecret,
        @NotNull @DurationMin(seconds = 1) Duration tokenLifetime,
        @Valid @NotNull Account operator,
        @Valid @NotNull Account admin) {

    public record Account(@NotBlank String username, @NotBlank String password) {}
}
