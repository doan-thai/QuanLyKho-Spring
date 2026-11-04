package com.syncstock.common.config;

import com.syncstock.common.security.*;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import static org.assertj.core.api.Assertions.assertThat;

class SessionValidationConfigurationTest {
    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(CommonAutoConfiguration.class))
            .withPropertyValues("jwt.secret=SessionConfigurationTestSecretAtLeast32Bytes");

    @Test void servicesUseRemoteValidationWithBoundedCacheByDefault() {
        runner.run(context -> {
            assertThat(context).hasSingleBean(SessionTokenValidator.class).hasSingleBean(JwtAuthenticationFilter.class);
            assertThat(context.getBean(SessionTokenValidator.class)).isInstanceOf(CachedSessionTokenValidator.class);
        });
    }

    @Test void authLocalValidatorReplacesRemoteValidationWithoutRecursion() {
        SessionTokenValidator local = (token, claims) -> false;
        runner.withBean(SessionTokenValidator.class, () -> local).run(context -> {
            assertThat(context).hasSingleBean(SessionTokenValidator.class).hasSingleBean(JwtAuthenticationFilter.class);
            assertThat(context.getBean(SessionTokenValidator.class)).isSameAs(local);
        });
    }

    @Test void configuredAuthOriginUsesServiceProofAndTokenInBody() throws Exception {
        var proof = new java.util.concurrent.atomic.AtomicReference<String>();
        var body = new java.util.concurrent.atomic.AtomicReference<String>();
        var server = com.sun.net.httpserver.HttpServer.create(new java.net.InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/internal/auth/session-check", exchange -> {
            proof.set(exchange.getRequestHeaders().getFirst("Authorization"));
            body.set(new String(exchange.getRequestBody().readAllBytes(), java.nio.charset.StandardCharsets.UTF_8));
            byte[] response = "{\"active\":true}".getBytes(java.nio.charset.StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, response.length);
            try (var output = exchange.getResponseBody()) { output.write(response); }
        });
        server.start();
        try {
            runner.withPropertyValues("AUTH_SERVICE_URL=http://127.0.0.1:" + server.getAddress().getPort()).run(context -> {
                JwtUtils jwt = context.getBean(JwtUtils.class);
                String token = jwt.generateToken(1, "test-user", "ThuKho");
                assertThat(context.getBean(SessionTokenValidator.class).isActive(token, jwt.getClaims(token))).isTrue();
                jwt.verifySessionCheckProof(proof.get().substring(7));
                assertThat(proof.get()).isNotEqualTo("Bearer " + token);
                assertThat(new com.fasterxml.jackson.databind.ObjectMapper().readTree(body.get()).get("token").asText()).isEqualTo(token);
            });
        } finally {
            server.stop(0);
        }
    }
}
