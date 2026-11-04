package com.syncstock.common.security;

import java.time.Duration;
import java.util.Map;
import org.springframework.http.HttpHeaders;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

public class RemoteSessionStatusClient {
    private final RestClient client;
    private final JwtUtils jwt;

    public RemoteSessionStatusClient(String authUrl, JwtUtils jwt) {
        this.jwt = jwt;
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(2));
        factory.setReadTimeout(Duration.ofSeconds(2));
        // Do not use an application RestClient.Builder that forwards user credentials.
        client = RestClient.builder().baseUrl(authUrl).requestFactory(factory).build();
    }

    public boolean isActive(String token) {
        try {
            SessionStatus result = client.post().uri("/internal/auth/session-check")
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + jwt.generateSessionCheckProof())
                    .body(Map.of("token", token)).retrieve().body(SessionStatus.class);
            if (result == null || result.active() == null) {
                throw new SessionValidationUnavailableException();
            }
            return result.active();
        } catch (RestClientException ex) {
            // Avoid leaking request/response bodies or credentials through exceptions/logs.
            throw new SessionValidationUnavailableException();
        }
    }

    public record SessionStatus(Boolean active) {}
}
