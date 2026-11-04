package com.syncstock.auth.controller;

import com.syncstock.auth.service.AuthSessionTokenValidator;
import com.syncstock.common.security.JwtUtils;
import io.jsonwebtoken.JwtException;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequiredArgsConstructor
public class SessionStatusController {
    private final JwtUtils jwt;
    private final AuthSessionTokenValidator sessions;

    @PostMapping("/internal/auth/session-check")
    public ResponseEntity<SessionStatus> check(@RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String proof,
                               @Valid @RequestBody SessionRequest request) {
        try {
            if (proof == null || !proof.startsWith("Bearer ")) {
                throw new IllegalArgumentException();
            }
            jwt.verifySessionCheckProof(proof.substring(7));
        } catch (JwtException | IllegalArgumentException ex) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        }
        try {
            return ResponseEntity.ok(new SessionStatus(sessions.isActive(request.token(), jwt.getClaims(request.token()))));
        } catch (JwtException | IllegalArgumentException ex) {
            return ResponseEntity.ok(new SessionStatus(false));
        }
    }

    public record SessionRequest(@NotBlank @Size(max = 8192) String token) {}
    public record SessionStatus(boolean active) {}

    @ExceptionHandler(org.springframework.http.converter.HttpMessageNotReadableException.class)
    public ResponseEntity<Void> malformedRequest() {
        // Do not pass malformed credential bodies to a handler that logs exception details.
        return ResponseEntity.badRequest().build();
    }
}
