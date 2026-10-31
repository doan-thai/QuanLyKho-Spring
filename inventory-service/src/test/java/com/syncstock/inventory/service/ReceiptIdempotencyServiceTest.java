package com.syncstock.inventory.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;
import java.math.BigDecimal;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class ReceiptIdempotencyServiceTest {
    private final ReceiptIdempotencyService service = new ReceiptIdempotencyService(null, new ObjectMapper(), null);

    @Test
    void fingerprintIgnoresObjectOrderAndDecimalScaleButKeepsContentAndItemOrder() {
        assertEquals(service.fingerprint(Map.of("price", new BigDecimal("1.00"), "note", "a")),
                service.fingerprint(Map.of("note", "a", "price", 1)));
        assertNotEquals(service.fingerprint(Map.of("note", "a")), service.fingerprint(Map.of("note", "a ")));
        assertNotEquals(service.fingerprint(List.of(1, 2)), service.fingerprint(List.of(2, 1)));
        assertNotEquals(service.fingerprint(Map.of("note", "")), service.fingerprint(Collections.singletonMap("note", null)));
    }

    @Test
    void invalidKeyOrMissingUserNeverStartsWork() {
        for (String key : Arrays.asList(null, "", "1-1-1-1-1", UUID.randomUUID().toString().toUpperCase())) {
            assertEquals(400, assertThrows(ResponseStatusException.class,
                    () -> service.execute(1, "IMPORT", key, Map.of(), () -> fail("Work must not run")))
                    .getStatusCode().value());
        }
        assertEquals(401, assertThrows(ResponseStatusException.class,
                () -> service.execute(null, "IMPORT", UUID.randomUUID().toString(), Map.of(), () -> fail("Work must not run")))
                .getStatusCode().value());
    }
}
