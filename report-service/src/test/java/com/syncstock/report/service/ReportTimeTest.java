package com.syncstock.report.service;

import com.syncstock.report.client.InventoryReportClient;
import com.syncstock.report.dto.TransactionReportItemDto;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.time.*;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ReportTimeTest {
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

    @Test
    void wholeVietnamPeriodAndExportsKeepReceiptLocalTimeUnderUtcJvm() throws Exception {
        assertEquals(ZoneOffset.UTC, ZoneId.systemDefault().normalized());
        var client = mock(InventoryReportClient.class);
        var service = new ReportService(client);
        var from = LocalDateTime.parse("2026-10-01T00:00:00");
        var to = LocalDateTime.parse("2026-10-31T23:59:59.999999");
        var rows = List.of(from, LocalDateTime.parse("2026-10-31T23:59:59"), to).stream()
                .map(date -> TransactionReportItemDto.builder().type("IMPORT").quantity(1).date(date).build()).toList();
        when(client.getFilteredHistory(from, to, "IMPORT")).thenReturn(rows);
        assertEquals(rows, service.getTransactions("2026-10-01", "2026-10-31", "IMPORT", 200));
        var csv = new String(service.exportReport("2026-10-01", "2026-10-31", "inward", "csv"), StandardCharsets.UTF_8);
        assertTrue(csv.contains("2026-10-31T23:59:59.999999"));
        assertFalse(csv.contains("Z"));
        try (var book = new XSSFWorkbook(new ByteArrayInputStream(
                service.exportReport("2026-10-01", "2026-10-31", "inward", "xlsx")))) {
            assertEquals(to.toString(), book.getSheetAt(0).getRow(3).getCell(7).getStringCellValue());
        }
        var midnight = LocalDateTime.parse("2026-11-01T00:00:00");
        service.getTransactions(midnight.toString(), midnight.toString(), null, 10);
        verify(client).getFilteredHistory(midnight, midnight, null);
    }
}
