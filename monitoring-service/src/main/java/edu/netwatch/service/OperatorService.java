package edu.netwatch.service;

import edu.netwatch.config.Settings;
import edu.netwatch.dto.Api.*;
import edu.netwatch.model.*;
import edu.netwatch.model.Activity.*;
import edu.netwatch.repository.*;
import java.time.Instant;
import java.util.*;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import static org.springframework.http.HttpStatus.*;

@Service
@Transactional(readOnly = true)
public class OperatorService {
    private final DeviceRepository devices;
    private final MeasurementRepository measurements;
    private final ActivityRepository activities;
    private final Settings settings;

    public OperatorService(DeviceRepository devices, MeasurementRepository measurements,
                           ActivityRepository activities, Settings settings) {
        this.devices = devices;
        this.measurements = measurements;
        this.activities = activities;
        this.settings = settings;
    }

    private Device device(String id) {
        return devices.findById(id).orElseThrow(() -> new ResponseStatusException(NOT_FOUND, "Unknown device"));
    }

    public List<Summary> list(Device.Status status) {
        return (status == null ? devices.findAll() : devices.findByStatus(status)).stream().map(Summary::new).toList();
    }

    public Detail detail(String id) {
        var d = device(id);
        var latest = measurements.findFirstByDeviceIdOrderByMeasuredAtDescIdDesc(id).map(Sample::new);
        var command = Optional.ofNullable(d.activeCommandId).flatMap(activities::findById).map(Command::new);
        return new Detail(new Summary(d), latest.orElse(null), command.orElse(null));
    }

    public Sample sample(String id, long sampleId) {
        return measurements.findByDeviceIdAndId(id, sampleId).map(Sample::new)
                .orElseThrow(() -> new ResponseStatusException(NOT_FOUND, "Unknown measurement"));
    }

    public List<Sample> history(String id, Instant from, Instant to, Integer limit) {
        int size = limit == null ? settings.historyLimit() : limit;
        if (from.isAfter(to) || size < 1 || size > settings.historyLimit()) {
            throw new ResponseStatusException(BAD_REQUEST, "Invalid time range or result limit");
        }
        device(id);
        return measurements.findByDeviceIdAndMeasuredAtBetweenOrderByMeasuredAtDescIdDesc(id, from, to, Limit.of(size))
                .stream().map(Sample::new).toList();
    }

    public List<Alert> openAlerts() {
        return activities.findByRuleIsNotNullAndAcknowledgedAtIsNullOrderByIdDesc().stream().map(Alert::new).toList();
    }

    @Transactional
    public Alert acknowledge(long id, String user) {
        var alert = activities.findByIdAndRuleIsNotNull(id)
                .orElseThrow(() -> new ResponseStatusException(NOT_FOUND, "Unknown alert"));
        if (alert.acknowledgedAt != null) throw new ResponseStatusException(CONFLICT, "Already acknowledged");
        alert.acknowledgedAt = Instant.now();
        alert.acknowledgedBy = user;
        activities.flush();
        return new Alert(alert);
    }

    @Transactional
    public Command issue(String id, CommandType type) {
        var command = activities.save(Activity.command(device(id), type));
        if (devices.reserve(id, command.id) != 1) {
            throw new ResponseStatusException(CONFLICT, "Command already in progress");
        }
        return new Command(command);
    }

    @Transactional
    public void delete(String id) { devices.delete(device(id)); }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Stats stats() {
        var byStatus = new EnumMap<Device.Status, Long>(Device.Status.class);
        for (var status : Device.Status.values()) byStatus.put(status, devices.countByStatus(status));
        var commands = new EnumMap<State, Long>(State.class);
        for (State state : State.values()) commands.put(state, activities.countByCommandStatus(state));
        return new Stats(byStatus, measurements.count(), activities.countByRuleIsNotNullAndAcknowledgedAtIsNull(), commands);
    }
}
