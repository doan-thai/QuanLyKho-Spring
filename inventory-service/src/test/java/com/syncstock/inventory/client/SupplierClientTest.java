package com.syncstock.inventory.client;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpHeaders;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.client.RestClient;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.springframework.web.server.ResponseStatusException;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

class SupplierClientTest {
    HttpServer server;
    SupplierClient client;
    int status = 200;
    String body = "{\"id\":7,\"name\":\"Original supplier\",\"isActive\":true}";
    long delay;
    AtomicInteger calls = new AtomicInteger();
    AtomicReference<String> authorization = new AtomicReference<>(), cookie = new AtomicReference<>();
    java.util.concurrent.ExecutorService executor;

    @BeforeEach
    void start() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        executor = Executors.newVirtualThreadPerTaskExecutor();
        server.setExecutor(executor);
        server.createContext("/api/supplier/7", exchange -> {
            calls.incrementAndGet();
            authorization.set(exchange.getRequestHeaders().getFirst(HttpHeaders.AUTHORIZATION));
            cookie.set(exchange.getRequestHeaders().getFirst(HttpHeaders.COOKIE));
            try { Thread.sleep(delay); }
            catch (InterruptedException ex) { Thread.currentThread().interrupt(); }
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            try {
                exchange.sendResponseHeaders(status, bytes.length);
                exchange.getResponseBody().write(bytes);
            } finally { exchange.close(); }
        });
        server.start();
        client = new SupplierClient(RestClient.builder(), "http://127.0.0.1:" + server.getAddress().getPort());
    }

    @AfterEach
    void stop() {
        RequestContextHolder.resetRequestAttributes();
        TransactionSynchronizationManager.clear();
        server.stop(0);
        executor.shutdownNow();
    }

    @Test
    void checksUncachedStateAndForwardsCallerAuthentication() {
        var request = new MockHttpServletRequest();
        request.addHeader(HttpHeaders.AUTHORIZATION, "Bearer test-only-token");
        request.addHeader(HttpHeaders.COOKIE, "test-session=test-only-cookie");
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
        assertEquals("Original supplier", client.requireActive(7).name());
        assertEquals("Bearer test-only-token", authorization.get());
        assertNull(cookie.get(), "Internal requests must not forward browser cookies");
        body = "{\"id\":7,\"name\":\"Renamed supplier\",\"isActive\":false}";
        assertStatus(422);
        assertEquals(2, calls.get());
    }

    @ParameterizedTest
    @ValueSource(ints = {404, 500, 503, 401, 403})
    void mapsRemoteErrorsWithoutLeakingTheirBodies(int remoteStatus) {
        status = remoteStatus;
        body = "remote-private-details";
        var error = assertStatus(remoteStatus == 404 ? 404 : 503);
        assertFalse(error.getReason().contains(body));
    }

    @ParameterizedTest
    @ValueSource(strings = {"{}", "null", "invalid-json", "{\"id\":8,\"name\":\"wrong\",\"isActive\":true}",
            "{\"id\":7,\"name\":\"\",\"isActive\":true}", "{\"id\":7,\"name\":\"missing activity\"}"})
    void rejectsInvalidRemoteResponses(String response) {
        body = response;
        assertStatus(503);
    }

    @Test
    void timeoutAndConnectionFailureReturnServiceUnavailable() {
        delay = 4000;
        assertStatus(503);
        server.stop(0);
        assertStatus(503);
    }

    @Test
    void refusesHttpWhileATransactionIsActive() {
        TransactionSynchronizationManager.setActualTransactionActive(true);
        assertThrows(IllegalStateException.class, () -> client.requireActive(7));
        assertEquals(0, calls.get());
    }

    private ResponseStatusException assertStatus(int expected) {
        var error = assertThrows(ResponseStatusException.class, () -> client.requireActive(7));
        assertEquals(expected, error.getStatusCode().value());
        return error;
    }
}
