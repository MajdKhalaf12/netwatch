package edu.netwatch.controller;

import edu.netwatch.dto.Api.*;
import edu.netwatch.security.DeviceKeyFilter.Identity;
import edu.netwatch.service.DeviceService;
import jakarta.validation.Valid;
import java.net.URI;
import java.util.List;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api")
public class DeviceController {
    private final DeviceService devices;

    public DeviceController(DeviceService devices) { this.devices = devices; }

    @PostMapping("/devices")
    ResponseEntity<Registered> register(@Valid @RequestBody Registration input) {
        var result = devices.register(input);
        return ResponseEntity.created(URI.create("/api/devices/" + result.id())).body(result);
    }

    @PostMapping("/device/heartbeat")
    ResponseEntity<Void> heartbeat(@AuthenticationPrincipal Identity caller) {
        devices.heartbeat(caller);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/device/disconnect")
    ResponseEntity<Void> disconnect(@AuthenticationPrincipal Identity caller) {
        devices.disconnect(caller);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/device/measurements")
    ResponseEntity<Sample> record(@AuthenticationPrincipal Identity caller, @Valid @RequestBody Reading reading) {
        Sample sample = devices.record(caller, List.of(reading)).getFirst();
        return ResponseEntity.created(location(caller, sample)).body(sample);
    }

    @PostMapping("/device/measurements/batch")
    ResponseEntity<List<Sample>> batch(@AuthenticationPrincipal Identity caller, @Valid @RequestBody Batch batch) {
        var saved = devices.record(caller, batch.measurements());
        return ResponseEntity.created(location(caller, saved.getFirst())).body(saved);
    }

    private URI location(Identity caller, Sample sample) {
        return URI.create("/api/devices/" + caller.id() + "/measurements/" + sample.id());
    }

    @PostMapping("/device/commands/claim")
    ResponseEntity<Command> claim(@AuthenticationPrincipal Identity caller) {
        return devices.claim(caller).map(ResponseEntity::ok).orElseGet(() -> ResponseEntity.noContent().build());
    }

    @PutMapping("/device/commands/{id}/result")
    ResponseEntity<Void> report(@AuthenticationPrincipal Identity caller, @PathVariable long id,
                                @Valid @RequestBody Report report) {
        devices.report(caller, id, report.status());
        return ResponseEntity.noContent().build();
    }
}
