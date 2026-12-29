package edu.netwatch.service;

import edu.netwatch.config.Settings;
import edu.netwatch.dto.Api.*;
import edu.netwatch.model.*;
import edu.netwatch.model.Activity.*;
import edu.netwatch.repository.*;
import edu.netwatch.security.DeviceKeyFilter;
import edu.netwatch.security.DeviceKeyFilter.Identity;
import edu.netwatch.websocket.Events.*;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.*;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import static edu.netwatch.model.Device.Status.*;
import static org.springframework.http.HttpStatus.*;

@Service
@Transactional
public class DeviceService {
    private final DeviceRepository devices;
    private final MeasurementRepository measurements;
    private final ActivityRepository activities;
    private final Settings settings;
    private final AlertRules rules;
    private final ApplicationEventPublisher events;
    private final SecureRandom random = new SecureRandom();

    public DeviceService(DeviceRepository devices, MeasurementRepository measurements, ActivityRepository activities,
                         Settings settings, ApplicationEventPublisher events) {
        this.devices = devices;
        this.measurements = measurements;
        this.activities = activities;
        this.settings = settings;
        this.events = events;
        rules = new AlertRules(settings.cpuLimit(), settings.memoryLimit());
    }

    public Registered register(Registration input) {
        if (devices.existsById(input.id())) throw new ResponseStatusException(CONFLICT, "Device already registered");
        byte[] secret = new byte[32];
        random.nextBytes(secret);
        String key = Base64.getUrlEncoder().withoutPadding().encodeToString(secret);
        devices.save(new Device(input.id(), input.name().strip(), DeviceKeyFilter.hash(key)));
        events.publishEvent(new DeviceStatus(input.id(), null, ONLINE));
        return new Registered(input.id(), key);
    }

    private Device heard(Identity caller, Device.Status status) {
        Device d = devices.findByIdAndKeyHash(caller.id(), caller.hash())
                .orElseThrow(() -> new ResponseStatusException(UNAUTHORIZED, "Device no longer registered"));
        if (d.status != status) events.publishEvent(new DeviceStatus(caller.id(), d.status, status));
        d.status = status;
        d.lastSeen = Instant.now();
        return d;
    }

    public void heartbeat(Identity caller) { heard(caller, ONLINE); }

    public void disconnect(Identity caller) { heard(caller, DISCONNECTED); }

    public List<Sample> record(Identity caller, List<Reading> batch) {
        if (batch.size() > settings.batchLimit()) {
            throw new ResponseStatusException(BAD_REQUEST, "Batch exceeds " + settings.batchLimit() + " readings");
        }
        Device device = heard(caller, ONLINE);
        var saved = new ArrayList<Sample>();
        for (Reading reading : batch) {
            saved.add(new Sample(measurements.save(new Measurement(device, reading))));
            rules.evaluate(reading).forEach((rule, value) -> raise(device, rule, value));
        }
        return saved;
    }

    private void raise(Device device, Rule rule, Double value) {
        activities.save(Activity.alert(device, rule, value));
        events.publishEvent(new AlertRaised(device.getId(), rule, value));
    }

    @Scheduled(fixedDelayString = "${netwatch.scan-interval}")
    public void timeOut() {
        Instant cutoff = Instant.now().minus(settings.heartbeatTimeout());
        for (String id : devices.silentSince(cutoff)) {
            if (devices.markOffline(id, cutoff) == 1) {
                events.publishEvent(new DeviceStatus(id, ONLINE, OFFLINE));
                raise(devices.getReferenceById(id), Rule.OFFLINE, null);
            }
        }
    }

    public Optional<Command> claim(Identity caller) {
        Device device = heard(caller, ONLINE);
        Long id = device.activeCommandId;
        if (id == null || activities.transition(id, caller.id(), State.PENDING, State.SENT) == 0) {
            return Optional.empty();
        }
        return activities.findById(id).map(Command::new);
    }

    public void report(Identity caller, long id, Result result) {
        heard(caller, ONLINE);
        State terminal = State.valueOf(result.name());
        if (activities.transition(id, caller.id(), State.SENT, terminal) != 1 || devices.release(caller.id(), id) != 1) {
            throw new ResponseStatusException(CONFLICT, "Command is not awaiting this device's result");
        }
        events.publishEvent(new CommandDone(caller.id(), id, terminal));
    }
}
