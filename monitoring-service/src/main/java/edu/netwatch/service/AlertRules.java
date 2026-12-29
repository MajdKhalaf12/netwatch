package edu.netwatch.service;

import edu.netwatch.dto.Api.Reading;
import edu.netwatch.model.Activity.Rule;
import java.util.EnumMap;
import java.util.Map;

public record AlertRules(int cpuLimit, int memoryLimit) {
    public Map<Rule, Double> evaluate(Reading sample) {
        var violations = new EnumMap<Rule, Double>(Rule.class);
        if (sample.cpu() > cpuLimit) violations.put(Rule.CPU_HIGH, sample.cpu());
        if (sample.memory() > memoryLimit) violations.put(Rule.MEMORY_HIGH, sample.memory());
        return violations;
    }
}
