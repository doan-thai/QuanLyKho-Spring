package com.syncstock.inventory.client;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.springframework.web.server.ResponseStatusException;

import java.net.http.HttpClient;
import java.time.Duration;

/** An uncached check; activity is guaranteed only at the instant of this read. */
@Component
public class SupplierClient {
    private final RestClient rest;

    public SupplierClient(RestClient.Builder builder,
            @Value("${supplier.service-url:http://localhost:8083}") String baseUrl) {
        var factory = new JdkClientHttpRequestFactory(HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(2)).build());
        factory.setReadTimeout(Duration.ofSeconds(3));
        rest = builder.baseUrl(baseUrl).requestFactory(factory).build();
    }

    public record Supplier(Integer id, String name, Boolean isActive) {}

    public Supplier requireActive(Integer id) {
        if (TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new IllegalStateException("Supplier lookup must run outside a database transaction");
        }
        try {
            var supplier = rest.get().uri("/api/supplier/{id}", id).headers(headers -> {
                if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attributes) {
                    // Use the caller's existing authentication; never log credentials.
                    var request = attributes.getRequest();
                    String authorization = request.getHeader(HttpHeaders.AUTHORIZATION);
                    String cookie = request.getHeader(HttpHeaders.COOKIE);
                    if (authorization != null) headers.set(HttpHeaders.AUTHORIZATION, authorization);
                    if (cookie != null) headers.set(HttpHeaders.COOKIE, cookie);
                }
            }).retrieve().body(Supplier.class);
            if (supplier == null || !id.equals(supplier.id()) || supplier.isActive() == null
                    || supplier.name() == null || supplier.name().isBlank() || supplier.name().length() > 200) {
                throw unavailable();
            }
            if (!supplier.isActive()) {
                throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY, "Nhà cung cấp đã ngừng hoạt động");
            }
            return supplier;
        } catch (RestClientResponseException ex) {
            if (ex.getStatusCode().value() == 404) {
                throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Không tìm thấy nhà cung cấp");
            }
            throw unavailable();
        } catch (RestClientException ex) {
            throw unavailable();
        }
    }

    private ResponseStatusException unavailable() {
        return new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                "Không thể kiểm tra nhà cung cấp. Vui lòng thử lại cùng khóa yêu cầu.");
    }
}
