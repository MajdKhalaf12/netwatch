package edu.netwatch;

import edu.netwatch.dto.Api.Reading;
import edu.netwatch.service.AlertRules;
import java.time.Instant;
import java.util.Map;
import org.junit.jupiter.api.Test;

import static edu.netwatch.model.Activity.Rule.*;
import static org.assertj.core.api.Assertions.assertThat;

class AlertRulesTest {
    private final AlertRules rules = new AlertRules(90, 85);

    private Reading reading(double cpu, double memory) {
        return new Reading(cpu, memory, 0L, 0L, Instant.EPOCH);
    }

    @Test void belowAndExactlyAtTheLimitsAreNormal() {
        assertThat(rules.evaluate(reading(40, 30))).isEmpty();
        assertThat(rules.evaluate(reading(90, 85))).isEmpty();
    }

    @Test void checksBothLimitsIndependently() {
        assertThat(rules.evaluate(reading(90.1, 70))).isEqualTo(Map.of(CPU_HIGH, 90.1));
        assertThat(rules.evaluate(reading(40, 85.1))).isEqualTo(Map.of(MEMORY_HIGH, 85.1));
        assertThat(rules.evaluate(reading(94, 99))).containsOnlyKeys(CPU_HIGH, MEMORY_HIGH);
    }
}
