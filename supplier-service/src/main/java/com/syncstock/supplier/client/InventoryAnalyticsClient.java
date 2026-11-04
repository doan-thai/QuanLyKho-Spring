package com.syncstock.supplier.client;

import com.syncstock.supplier.dto.ImportAnalyticsSnapshot;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.server.ResponseStatusException;
@Component
public class InventoryAnalyticsClient {

    private final RestClient restClient;

    public InventoryAnalyticsClient(
            RestClient.Builder restClientBuilder,
            @Value("${inventory.service.url:http://localhost:5002}") String inventoryServiceUrl
    ) {
        this.restClient = restClientBuilder
                .baseUrl(inventoryServiceUrl)
                .build();
    }

    public ImportAnalyticsSnapshot getSnapshot(String bearerToken) {
        var request = restClient.get().uri("/api/inventory/analytics/import-snapshot");
        if (bearerToken != null && !bearerToken.isBlank()) {
            String token = bearerToken.trim();
            request.header(HttpHeaders.AUTHORIZATION,
                    token.regionMatches(true, 0, "Bearer ", 0, 7) ? token : "Bearer " + token);
        }
        try {
            var snapshot = request.retrieve().body(ImportAnalyticsSnapshot.class);
            if (snapshot == null || snapshot.asOf() == null || snapshot.receipts() == null) {
                throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Incomplete inventory snapshot");
            }
            return snapshot;
        } catch (RestClientResponseException ex) {
            // Never log upstream bodies or credentials.
            throw new ResponseStatusException(HttpStatus.valueOf(ex.getStatusCode().value()),
                    "Inventory snapshot rejected");
        }
    }
}
