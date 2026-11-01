package com.syncstock.supplier.client;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.*;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;

class InventoryAnalyticsClientTest {
    @Test
    void readsCompleteSnapshotAndPassesAdminAuthorizationWithoutHistoryLimit() {
        var builder = RestClient.builder();
        var server = MockRestServiceServer.bindTo(builder).build();
        var client = new InventoryAnalyticsClient(builder, "http://inventory");
        server.expect(requestTo("http://inventory/api/inventory/analytics/import-snapshot"))
                .andExpect(method(HttpMethod.GET)).andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer test-token"))
                .andRespond(withSuccess("""
                        {"asOf":"2026-01-02T00:00:00","receipts":[
                          {"receiptId":1,"supplierId":2,"totalImportAmount":30.00,"importDate":"2026-01-01T00:00:00"}]}
                        """, MediaType.APPLICATION_JSON));
        assertEquals(1, client.getSnapshot("test-token").receipts().size());
        server.verify();
    }

    @Test
    void incompleteBodyAndUpstreamConflictCannotBecomeEmptySnapshot() {
        var builder = RestClient.builder();
        var server = MockRestServiceServer.bindTo(builder).build();
        var client = new InventoryAnalyticsClient(builder, "http://inventory");
        server.expect(requestTo("http://inventory/api/inventory/analytics/import-snapshot"))
                .andRespond(withSuccess("{}", MediaType.APPLICATION_JSON));
        server.expect(requestTo("http://inventory/api/inventory/analytics/import-snapshot"))
                .andRespond(withStatus(org.springframework.http.HttpStatus.CONFLICT));
        assertThrows(ResponseStatusException.class, () -> client.getSnapshot(null));
        var conflict = assertThrows(ResponseStatusException.class, () -> client.getSnapshot("Bearer test-token"));
        assertEquals(409, conflict.getStatusCode().value());
        server.verify();
    }
}
