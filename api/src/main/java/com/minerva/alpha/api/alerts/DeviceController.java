package com.minerva.alpha.api.alerts;

import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.minerva.alpha.alerts.DevicePlatform;
import com.minerva.alpha.alerts.PushDeviceService;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

@RestController
@RequestMapping("/api/v1/devices")
@Tag(name = "Push devices")
@SecurityRequirement(name = "bearer")
class DeviceController {

    private final PushDeviceService devices;

    DeviceController(PushDeviceService devices) {
        this.devices = devices;
    }

    @PutMapping
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Register this phone's Expo push token for alert notifications (call after each sign-in)")
    void register(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody RegisterRequest request) {
        devices.register(userId(jwt), request.token(), request.platform());
    }

    @DeleteMapping
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Stop notifications to this phone (call when signing out)")
    void unregister(@AuthenticationPrincipal Jwt jwt, @RequestParam String token) {
        devices.unregister(userId(jwt), token);
    }

    private static UUID userId(Jwt jwt) {
        return UUID.fromString(jwt.getSubject());
    }

    record RegisterRequest(@NotBlank String token, @NotNull DevicePlatform platform) {
    }
}
