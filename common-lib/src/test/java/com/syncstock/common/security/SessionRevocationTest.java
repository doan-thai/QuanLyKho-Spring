package com.syncstock.common.security;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.*;
import org.springframework.security.core.context.SecurityContextHolder;
import java.time.Duration;
import java.util.Date;
import java.util.concurrent.atomic.*;
import static org.junit.jupiter.api.Assertions.*;

class SessionRevocationTest {
    private final JwtUtils jwt = new JwtUtils("SessionRegressionTestSecretAtLeast32Bytes", "test", "test", 3600000);

    @AfterEach void clearContext() { SecurityContextHolder.clearContext(); }

    @Test void allReplicasRejectAtThirtySecondsEvenWithContinuousUse() throws Exception {
        AtomicLong time = new AtomicLong();
        AtomicBoolean active = new AtomicBoolean(true);
        AtomicInteger lookups = new AtomicInteger();
        var cache1 = new CachedSessionTokenValidator(token -> { lookups.incrementAndGet(); return active.get(); }, time::get);
        var cache2 = new CachedSessionTokenValidator(token -> { lookups.incrementAndGet(); return active.get(); }, time::get);
        String token = jwt.generateToken(1, "warehouse", "ThuKho", 0);
        for (var cache : new CachedSessionTokenValidator[]{cache1, cache2}) {
            assertEquals(200, request(new JwtAuthenticationFilter(jwt, cache), token, false));
        }
        active.set(false);
        for (int second = 1; second < 30; second++) {
            time.set(Duration.ofSeconds(second).toNanos());
            assertEquals(200, request(new JwtAuthenticationFilter(jwt, cache1), token, false));
        }
        assertEquals(2, lookups.get(), "Cache hits must not make HTTP calls or extend expiry");
        time.set(Duration.ofSeconds(30).toNanos());
        assertEquals(401, request(new JwtAuthenticationFilter(jwt, cache1), token, false));
        assertEquals(401, request(new JwtAuthenticationFilter(jwt, cache2), token, true));
        assertEquals(4, lookups.get());
        assertNull(SecurityContextHolder.getContext().getAuthentication());
    }

    @Test void expiredCacheNeverServesStaleWhenAuthIsDownAndRecovers() throws Exception {
        AtomicLong time = new AtomicLong();
        AtomicBoolean unavailable = new AtomicBoolean();
        var cache = new CachedSessionTokenValidator(token -> {
            if (unavailable.get()) throw new SessionValidationUnavailableException();
            return true;
        }, time::get);
        var filter = new JwtAuthenticationFilter(jwt, cache);
        String token = jwt.generateToken(1, "user", "ThuKho");
        assertEquals(200, request(filter, token, false));
        unavailable.set(true);
        time.set(Duration.ofSeconds(30).toNanos());
        assertEquals(503, request(filter, token, false));
        assertNull(SecurityContextHolder.getContext().getAuthentication());
        unavailable.set(false);
        assertEquals(200, request(filter, token, false));
    }

    @Test void lookupLatencyCountsTowardCacheAge() {
        AtomicLong time = new AtomicLong();
        AtomicInteger lookups = new AtomicInteger();
        var cache = new CachedSessionTokenValidator(token -> {
            lookups.incrementAndGet();
            time.addAndGet(Duration.ofSeconds(2).toNanos());
            return true;
        }, time::get);
        String token = jwt.generateToken(1, "user", "ThuKho");
        Claims claims = jwt.getClaims(token);
        assertTrue(cache.isActive(token, claims));
        time.set(Duration.ofSeconds(30).toNanos());
        assertTrue(cache.isActive(token, claims));
        assertEquals(2, lookups.get());
        var slow = new CachedSessionTokenValidator(t -> {
            time.addAndGet(Duration.ofSeconds(30).toNanos());
            return true;
        }, time::get);
        assertThrows(SessionValidationUnavailableException.class, () -> slow.isActive(token, claims));
    }

    @Test void unavailableAuthDatabaseReturns503WithoutAuthenticating() throws Exception {
        var filter = new JwtAuthenticationFilter(jwt, (token, claims) -> {
            throw new org.springframework.transaction.CannotCreateTransactionException("Database unavailable");
        });
        assertEquals(503, request(filter, jwt.generateToken(1, "user", "ThuKho"), false));
        assertNull(SecurityContextHolder.getContext().getAuthentication());
    }

    @Test void legacyJwtWithoutRevocationClaimsIsRejectedBeforeLookup() throws Exception {
        String legacy = Jwts.builder().subject("user").issuer("test").audience().add("test").and()
                .expiration(new Date(System.currentTimeMillis() + 3600000)).claim("userId", 1)
                .claim("username", "user").claim("role", "ThuKho").signWith(jwt.getSigningKey()).compact();
        var filter = new JwtAuthenticationFilter(jwt, (token, claims) -> { fail("No lookup for legacy JWT"); return true; });
        assertEquals(401, request(filter, legacy, false));
    }

    @Test void userTokensCannotCallInternalEndpointAndServiceProofCannotAuthenticateAsUser() {
        String user = jwt.generateToken(1, "admin", "Admin");
        assertThrows(io.jsonwebtoken.JwtException.class, () -> jwt.verifySessionCheckProof(user));
        String proof = jwt.generateSessionCheckProof();
        assertDoesNotThrow(() -> jwt.verifySessionCheckProof(proof));
        assertThrows(io.jsonwebtoken.JwtException.class, () -> jwt.getClaims(proof));
    }

    private int request(JwtAuthenticationFilter filter, String token, boolean cookie) throws Exception {
        SecurityContextHolder.clearContext();
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/inventory/stock");
        if (cookie) request.setCookies(new jakarta.servlet.http.Cookie("access_token", token));
        else request.addHeader("Authorization", "Bearer " + token);
        MockHttpServletResponse response = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain();
        filter.doFilter(request, response, chain);
        if (response.getStatus() != 200) assertNull(chain.getRequest());
        return response.getStatus();
    }
}
