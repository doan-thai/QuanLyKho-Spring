package com.syncstock.common.time;

import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.syncstock.common.dto.ErrorResponse;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class BusinessTimeTest {
    private static java.util.TimeZone originalZone;

    @org.junit.jupiter.api.BeforeAll
    static void useUtcJvm() {
        originalZone = java.util.TimeZone.getDefault();
        java.util.TimeZone.setDefault(java.util.TimeZone.getTimeZone("UTC"));
    }

    @org.junit.jupiter.api.AfterAll
    static void restoreJvmZone() {
        java.util.TimeZone.setDefault(originalZone);
    }

    @ParameterizedTest
    @CsvSource({
        "2026-10-31T16:59:59.123456789Z,2026-10-31T23:59:59.123456",
        "2026-10-31T17:00:00Z,2026-11-01T00:00:00"
    })
    void vietnamTimeUnderUtcJvmIsConvertedExactlyOnce(String instant, String local) throws Exception {
        assertEquals(ZoneOffset.UTC, ZoneId.systemDefault().normalized(), "Run tests with -Duser.timezone=UTC");
        Clock clock = Clock.fixed(Instant.parse(instant), ZoneOffset.UTC);
        LocalDateTime expected = LocalDateTime.parse(local);
        assertEquals(expected, BusinessTime.now(clock));
        // The clock's zone must not affect the business zone.
        assertEquals(expected, BusinessTime.now(clock.withZone(ZoneId.of("America/New_York"))));
        try (var time = mockStatic(BusinessTime.class)) {
            time.when(BusinessTime::now).thenReturn(expected);
            var error = ErrorResponse.of(400, "invalid");
            assertEquals(expected, error.getTimestamp());
            var mapper = JsonMapper.builder().addModule(new JavaTimeModule())
                    .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS).build();
            assertEquals(expected, LocalDateTime.parse(mapper.readTree(mapper.writeValueAsString(error))
                    .get("timestamp").asText()));
        }
    }
}
