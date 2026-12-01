package com.shramii.controller;

import com.shramii.dto.LocationMessage;
import com.shramii.dto.LocationUpdate;
import com.shramii.dto.TrackingErrorResponse;
import com.shramii.security.AuthenticatedUser;
import com.shramii.service.LocationService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.messaging.handler.annotation.MessageExceptionHandler;
import org.springframework.messaging.handler.annotation.MessageMapping;
import org.springframework.messaging.handler.annotation.Payload;
import org.springframework.messaging.handler.annotation.support.MethodArgumentNotValidException;
import org.springframework.messaging.simp.annotation.SendToUser;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

import java.security.Principal;
import java.time.Instant;

@RestController
@RequiredArgsConstructor
public class LocationController {

    private final LocationService locationService;

    @MessageMapping("/location")
    public void publishLocation(@Valid @Payload LocationMessage message, Principal principal) {
        if (principal instanceof Authentication auth
                && auth.getPrincipal() instanceof AuthenticatedUser user) {
            locationService.processLocationPing(message, user);
        }
    }

    @MessageExceptionHandler(MethodArgumentNotValidException.class)
    @SendToUser("/queue/errors")
    public TrackingErrorResponse handleValidationError(MethodArgumentNotValidException ex) {
        return new TrackingErrorResponse("Invalid location coordinates or orderId", Instant.now());
    }

    @GetMapping("/orders/{id}/location/latest")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<LocationUpdate> getLatestLocation(
            @PathVariable Long id,
            @AuthenticationPrincipal AuthenticatedUser currentUser
    ) {
        return ResponseEntity.ok(locationService.getLatestLocation(id, currentUser));
    }
}
