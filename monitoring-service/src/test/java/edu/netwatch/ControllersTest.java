package edu.netwatch;

import edu.netwatch.controller.*;
import edu.netwatch.dto.Api.*;
import edu.netwatch.repository.DeviceRepository;
import edu.netwatch.security.SecurityConfig;
import edu.netwatch.service.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.server.ResponseStatusException;

import static org.mockito.Mockito.*;
import static org.springframework.http.HttpStatus.*;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@ActiveProfiles("test")
@WebMvcTest({DeviceController.class, OperatorController.class})
@Import({SecurityConfig.class, LoginService.class})
class ControllersTest {
    @Autowired MockMvc mvc;
    @Autowired LoginService login;
    @MockitoBean DeviceService devices;
    @MockitoBean OperatorService operators;
    @MockitoBean DeviceRepository keys;

    @Test void registrationReturnsLocationAndRejectsInvalidInput() throws Exception {
        when(devices.register(any())).thenReturn(new Registered("NODE-7", "example"));
        mvc.perform(post("/api/devices").contentType(APPLICATION_JSON)
                .content("""
                        {"id":"NODE-7","name":"Router"}
                        """))
                .andExpect(status().isCreated()).andExpect(header().string("Location", "/api/devices/NODE-7"))
                .andExpect(jsonPath("$.apiKey").value("example"));
        mvc.perform(post("/api/devices").contentType(APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.error").value("Bad Request")).andExpect(jsonPath("$.message").isString())
                .andExpect(jsonPath("$.path").value("/api/devices")).andExpect(jsonPath("$.timestamp").exists());
        verify(devices, times(1)).register(any());
    }

    @Test void operatorCannotIssueCommandsAndMissingDeviceIsJson() throws Exception {
        String auth = "Bearer " + login.login(new Login("operator", "test-operator")).token();
        when(operators.detail("missing")).thenThrow(new ResponseStatusException(NOT_FOUND, "Unknown device"));
        mvc.perform(get("/api/devices/missing").header("Authorization", auth))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.message").value("Unknown device"))
                .andExpect(jsonPath("$.path").value("/api/devices/missing"));
        mvc.perform(post("/api/devices/NODE-7/commands").header("Authorization", auth))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.status").value(403));
        mvc.perform(get("/api/alerts")).andExpect(status().isUnauthorized()).andExpect(jsonPath("$.error").exists());
        verify(operators, never()).issue(any(), any());
    }
}
