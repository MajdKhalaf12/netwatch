package edu.netwatch.controller;

import edu.netwatch.dto.Api.*;
import edu.netwatch.model.Device;
import edu.netwatch.service.*;
import jakarta.validation.Valid;
import java.security.Principal;
import java.time.Instant;
import java.util.List;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api")
public class OperatorController {
    private final OperatorService operators;
    private final LoginService loginService;

    public OperatorController(OperatorService operators, LoginService loginService) {
        this.operators = operators;
        this.loginService = loginService;
    }

    @PostMapping("/login")
    Token login(@Valid @RequestBody Login input) { return loginService.login(input); }

    @GetMapping("/devices")
    List<Summary> list(@RequestParam(required = false) Device.Status status) { return operators.list(status); }

    @GetMapping("/devices/{id}")
    Detail detail(@PathVariable String id) { return operators.detail(id); }

    @GetMapping("/devices/{id}/measurements")
    List<Sample> history(@PathVariable String id, @RequestParam Instant from, @RequestParam Instant to,
                         @RequestParam(required = false) Integer limit) {
        return operators.history(id, from, to, limit);
    }

    @GetMapping("/devices/{id}/measurements/{sampleId}")
    Sample sample(@PathVariable String id, @PathVariable long sampleId) { return operators.sample(id, sampleId); }

    @GetMapping("/alerts")
    List<Alert> alerts() { return operators.openAlerts(); }

    @PutMapping("/alerts/{id}/acknowledgement")
    Alert acknowledge(@PathVariable long id, Principal principal) {
        return operators.acknowledge(id, principal.getName());
    }

    @PostMapping("/devices/{id}/commands")
    @ResponseStatus(HttpStatus.ACCEPTED)
    Command issue(@PathVariable String id, @Valid @RequestBody Issue issue) {
        return operators.issue(id, issue.type());
    }

    @DeleteMapping("/devices/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void delete(@PathVariable String id) { operators.delete(id); }

    @GetMapping("/stats")
    Stats stats() { return operators.stats(); }
}
