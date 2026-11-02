package com.syncstock.auth;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.syncstock.auth.dto.*;
import com.syncstock.auth.entity.User;
import com.syncstock.auth.repository.UserRepository;
import com.syncstock.auth.service.*;
import com.syncstock.common.security.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.*;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import java.net.URI;
import java.net.http.*;
import java.time.Duration;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "spring.datasource.url=jdbc:h2:mem:session_regression;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1",
        "spring.datasource.driver-class-name=org.h2.Driver", "spring.datasource.username=sa", "spring.datasource.password=",
        "spring.jpa.hibernate.ddl-auto=validate", "jwt.secret=SessionRegressionTestSecretAtLeast32Bytes",
        "jwt.expiration-ms=120000", "ADMIN_INITIAL_PASSWORD=TestAdmin123"
})
class SessionRevocationIntegrationTest {
    @LocalServerPort int port;
    @Autowired AuthService auth;
    @Autowired UserService management;
    @Autowired UserRepository users;
    @Autowired JwtUtils jwt;
    @Autowired PasswordEncoder passwords;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;
    @Autowired org.springframework.transaction.PlatformTransactionManager transactions;
    @Autowired SessionTokenValidator localValidator;
    private final HttpClient http = HttpClient.newHttpClient();

    @AfterEach void clearContext() { SecurityContextHolder.clearContext(); }

    @Test void cookieCannotMutateAccountsButBearerLoginAndLogoutWork() throws Exception {
        User admin = createUser();
        admin.setRole("Admin");
        users.saveAndFlush(admin);
        User target = createUser();
        String token = login(admin.getUsername(), "Password123");
        URI uri = URI.create("http://localhost:" + port + "/api/auth/users/" + target.getId() + "/role");
        String payload = json.writeValueAsString(Map.of("role", "KeToan"));
        var forged = HttpRequest.newBuilder(uri).header("Content-Type", "application/json")
                .header("Cookie", "access_token=" + token)
                .PUT(HttpRequest.BodyPublishers.ofString(payload)).build();
        assertEquals(401, http.send(forged, HttpResponse.BodyHandlers.ofString()).statusCode());
        assertEquals("ThuKho", users.findById(target.getId()).orElseThrow().getRole());
        var legitimate = HttpRequest.newBuilder(uri).header("Content-Type", "application/json")
                .header("Authorization", "Bearer " + token)
                .PUT(HttpRequest.BodyPublishers.ofString(payload)).build();
        assertEquals(200, http.send(legitimate, HttpResponse.BodyHandlers.ofString()).statusCode());
        assertEquals("KeToan", users.findById(target.getId()).orElseThrow().getRole());
        assertEquals(200, post("/api/auth/logout", Map.of(), token).statusCode());
        assertFalse(localValidator.isActive(token, jwt.getClaims(token)));
        assertEquals(401, http.send(legitimate, HttpResponse.BodyHandlers.ofString()).statusCode());
    }

    @ParameterizedTest
    @ValueSource(strings = {"lock", "role", "delete", "logout"})
    void tokenRevokedAcrossReplicasWithinThirtySeconds(String action) throws Exception {
        User user = createUser();
        String token = login(user.getUsername(), "Password123");
        long initialVersion = user.getTokenVersion();
        AtomicLong time = new AtomicLong();
        var remote = new RemoteSessionStatusClient("http://localhost:" + port, jwt);
        var replica1 = new JwtAuthenticationFilter(jwt, new CachedSessionTokenValidator(remote::isActive, time::get));
        var replica2 = new JwtAuthenticationFilter(jwt, new CachedSessionTokenValidator(remote::isActive, time::get));
        assertEquals(200, filtered(replica1, token));
        assertEquals(200, filtered(replica2, token));

        switch (action) {
            case "lock" -> management.updateStatus(user.getId(), new UpdateStatusRequest(false), -1);
            case "role" -> management.updateRole(user.getId(), new UpdateRoleRequest("KeToan"));
            case "delete" -> management.deleteUser(user.getId(), -1);
            case "logout" -> {
                assertEquals(200, post("/api/auth/logout", Map.of(), token).statusCode());
                // Retry must be idempotent even after revocation.
                assertEquals(200, post("/api/auth/logout", Map.of(), token).statusCode());
            }
        }
        assertFalse(remote.isActive(token));
        assertFalse(localValidator.isActive(token, jwt.getClaims(token)));
        if (action.equals("lock") || action.equals("role")) {
            assertEquals(initialVersion + 1, users.findById(user.getId()).orElseThrow().getTokenVersion());
        }
        time.set(Duration.ofSeconds(29).toNanos());
        assertEquals(200, filtered(replica1, token));
        time.set(Duration.ofSeconds(30).toNanos());
        assertEquals(401, filtered(replica1, token));
        assertEquals(401, filtered(replica2, token));
        if (action.equals("lock")) {
            assertEquals(401, post("/api/auth/login", Map.of("username", user.getUsername(), "password", "Password123"), null).statusCode());
            management.updateStatus(user.getId(), new UpdateStatusRequest(true), -1);
            assertFalse(remote.isActive(token), "Unlock must never revive the old token");
            assertTrue(remote.isActive(login(user.getUsername(), "Password123")));
        } else if (action.equals("role")) {
            String replacement = login(user.getUsername(), "Password123");
            assertEquals("KeToan", jwt.getRole(replacement));
            assertTrue(remote.isActive(replacement));
        } else if (action.equals("delete")) {
            assertEquals(401, post("/api/auth/login", Map.of("username", user.getUsername(), "password", "Password123"), null).statusCode());
        } else {
            assertTrue(remote.isActive(login(user.getUsername(), "Password123")), "Logout revokes only this session");
        }
    }

    @Test void registrationPreservesLeadingAndTrailingSpaces() throws Exception {
        String username = "spaces-" + UUID.randomUUID();
        String raw = " Password123 ";
        assertEquals(201, post("/api/auth/register", Map.of("username", username, "password", raw), null).statusCode());
        String hash = users.findByUsername(username).orElseThrow().getPasswordHash();
        assertTrue(passwords.matches(raw, hash));
        assertFalse(passwords.matches(raw.trim(), hash));
        assertTrue(new RemoteSessionStatusClient("http://localhost:" + port, jwt).isActive(login(username, raw)));
        assertEquals(401, post("/api/auth/login", Map.of("username", username, "password", raw.trim()), null).statusCode());
        assertEquals(hash, users.findByUsername(username).orElseThrow().getPasswordHash());
    }

    @Test void managedCreationPreservesSpacesAndLegacyHashIsNeverRewritten() throws Exception {
        String raw = " Password123 ";
        var managed = management.createUser(CreateManagedUserRequest.builder().username("managed-" + UUID.randomUUID())
                .password(raw).role("ThuKho").build());
        assertNotNull(login(managed.getUsername(), raw));
        // Old creation could trim an eight-character input down to a shorter password.
        String legacyPassword = "Aa1a";
        String oldHash = passwords.encode(legacyPassword);
        User legacy = users.saveAndFlush(User.builder().username("legacy-" + UUID.randomUUID())
                .passwordHash(oldHash).role("ThuKho").isActive(true).build());
        String token = login(legacy.getUsername(), legacyPassword);
        assertEquals(0L, jwt.getClaims(token).get("tokenVersion", Long.class));
        assertEquals(oldHash, users.findById(legacy.getId()).orElseThrow().getPasswordHash());
        assertEquals(401, post("/api/auth/login", Map.of("username", legacy.getUsername(), "password", " " + legacyPassword + " "), null).statusCode());
    }

    @Test void logoutRevokesOnlyExplicitBearerAndClearsLegacyCookie() throws Exception {
        User user = createUser();
        String bearer = login(user.getUsername(), "Password123");
        String cookie = login(user.getUsername(), "Password123");
        String expiredId = UUID.randomUUID().toString();
        jdbc.update("INSERT INTO revoked_tokens (jti, expires_at_ms) VALUES (?, ?)", expiredId, 1L);
        HttpRequest req = HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/auth/logout"))
                .header("Authorization", "Bearer " + bearer).header("Cookie", "access_token=" + cookie)
                .POST(HttpRequest.BodyPublishers.noBody()).build();
        var response = http.send(req, HttpResponse.BodyHandlers.ofString());
        assertEquals(200, response.statusCode());
        assertTrue(response.headers().firstValue("Set-Cookie").orElseThrow().contains("Max-Age=0"));
        assertFalse(localValidator.isActive(bearer, jwt.getClaims(bearer)));
        assertTrue(localValidator.isActive(cookie, jwt.getClaims(cookie)), "Cookie cannot select a session for revocation");
        assertEquals(jwt.getClaims(bearer).getExpiration().getTime(),
                jdbc.queryForObject("SELECT expires_at_ms FROM revoked_tokens WHERE jti = ?", Long.class, jwt.getClaims(bearer).getId()));
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM revoked_tokens WHERE jti = ?", Integer.class, jwt.getClaims(cookie).getId()));
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM revoked_tokens WHERE jti = ?", Integer.class, expiredId));
    }

    @Test void internalEndpointRejectsMissingProofAndUserAccessTokens() throws Exception {
        User user = createUser();
        String token = login(user.getUsername(), "Password123");
        assertEquals(401, post("/internal/auth/session-check", Map.of("token", token), null).statusCode());
        assertEquals(401, post("/internal/auth/session-check", Map.of("token", token), token).statusCode());
        assertTrue(new RemoteSessionStatusClient("http://localhost:" + port, jwt).isActive(token));
        assertEquals(400, post("/internal/auth/session-check", Map.of("token", Map.of("invalid", "credential")),
                jwt.generateSessionCheckProof()).statusCode());
    }

    @Test void passwordByteLimitIsValidatedWithoutChangingStoredCredentials() throws Exception {
        String username = "long-" + UUID.randomUUID();
        assertEquals(400, post("/api/auth/register", Map.of("username", username, "password", "Aa1" + "đ".repeat(35)), null).statusCode());
        assertTrue(users.findByUsername(username).isEmpty());
        assertEquals(201, post("/api/auth/register", Map.of("username", username, "password", "Aa1" + "đ".repeat(34)), null).statusCode());
        assertNotNull(login(username, "Aa1" + "đ".repeat(34)));
        String boundaryUser = "limit-" + UUID.randomUUID();
        String boundaryPassword = "Aa1" + "x".repeat(69);
        assertEquals(201, post("/api/auth/register", Map.of("username", boundaryUser, "password", boundaryPassword), null).statusCode());
        assertNotNull(login(boundaryUser, boundaryPassword));
    }

    @Test void rolledBackAccountChangesAndLogoutDoNotRevokeCommittedTokens() throws Exception {
        User user = createUser();
        String token = login(user.getUsername(), "Password123");
        var template = new org.springframework.transaction.support.TransactionTemplate(transactions);
        template.executeWithoutResult(status -> {
            management.updateRole(user.getId(), new UpdateRoleRequest("KeToan"));
            users.flush();
            status.setRollbackOnly();
        });
        assertEquals(0L, users.findById(user.getId()).orElseThrow().getTokenVersion());
        assertTrue(localValidator.isActive(token, jwt.getClaims(token)));
        template.executeWithoutResult(status -> {
            var request = new MockHttpServletRequest();
            request.addHeader("Authorization", "Bearer " + token);
            auth.logout(request, new MockHttpServletResponse());
            status.setRollbackOnly();
        });
        assertTrue(localValidator.isActive(token, jwt.getClaims(token)));
    }

    private User createUser() {
        return users.saveAndFlush(User.builder().username("user-" + UUID.randomUUID())
                .passwordHash(passwords.encode("Password123")).role("ThuKho").isActive(true).build());
    }

    private String login(String username, String password) throws Exception {
        var response = post("/api/auth/login", Map.of("username", username, "password", password), null);
        assertEquals(200, response.statusCode());
        assertTrue(response.headers().firstValue("Set-Cookie").orElseThrow().contains("Max-Age=0"));
        return json.readTree(response.body()).get("token").asText();
    }

    private HttpResponse<String> post(String path, Object body, String token) throws Exception {
        var request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body)));
        if (token != null) request.header("Authorization", "Bearer " + token);
        return http.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }

    private int filtered(JwtAuthenticationFilter filter, String token) throws Exception {
        SecurityContextHolder.clearContext();
        var request = new MockHttpServletRequest("GET", "/api/inventory/stock");
        request.addHeader("Authorization", "Bearer " + token);
        var response = new MockHttpServletResponse();
        var chain = new MockFilterChain();
        filter.doFilter(request, response, chain);
        if (response.getStatus() != 200) assertNull(chain.getRequest());
        return response.getStatus();
    }
}
