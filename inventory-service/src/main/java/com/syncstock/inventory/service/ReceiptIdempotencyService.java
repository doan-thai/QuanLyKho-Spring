package com.syncstock.inventory.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.syncstock.inventory.dto.ReceiptResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.dao.TransientDataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.function.Supplier;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class ReceiptIdempotencyService {
    private final JdbcTemplate jdbc;
    private final ObjectMapper mapper;
    private final PlatformTransactionManager transactionManager;

    /** Short, non-locking replay check, completed before any external HTTP call. */
    public Optional<ReceiptResponse> findCompleted(Integer userId, String operation, String key, Object request) {
        validateIdentity(userId, key);
        String hash = fingerprint(request);
        TransactionTemplate tx = new TransactionTemplate(transactionManager);
        tx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        tx.setReadOnly(true);
        return tx.execute(status -> jdbc.query(
                "SELECT request_hash,response_json FROM receipt_idempotency "
                        + "WHERE user_id=? AND operation=? AND idempotency_key=? AND expires_at>?",
                rs -> {
                    if (!rs.next()) return Optional.empty();
                    if (!hash.equals(rs.getString(1))) throw new ResponseStatusException(HttpStatus.CONFLICT,
                            "Idempotency-Key đã dùng với nội dung khác");
                    try { return Optional.of(mapper.readValue(rs.getString(2), ReceiptResponse.class)); }
                    catch (Exception error) { throw new IllegalStateException("Cannot read receipt response", error); }
                }, userId, operation, key, Timestamp.from(Instant.now())));
    }

    private void validateIdentity(Integer userId, String key) {
        if (userId == null) throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
        try {
            if (key == null || !UUID.fromString(key).toString().equals(key)) throw new IllegalArgumentException();
        } catch (IllegalArgumentException ex) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Idempotency-Key phải là UUID chữ thường hợp lệ");
        }
    }

    public ReceiptResponse execute(Integer userId, String operation, String key, Object request,
                                   Supplier<ReceiptResponse> work) {
        validateIdentity(userId, key);
        String hash = fingerprint(request);
        TransactionTemplate tx = new TransactionTemplate(transactionManager);
        tx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        try {
            return tx.execute(status -> {
                var expiries = jdbc.queryForList("SELECT expires_at FROM receipt_idempotency WHERE user_id=? AND operation=? AND idempotency_key=?", Timestamp.class, userId, operation, key);
                if (!expiries.isEmpty() && !expiries.getFirst().toInstant().isAfter(Instant.now())) {
                    jdbc.update("DELETE FROM receipt_idempotency WHERE user_id=? AND operation=? AND idempotency_key=? AND expires_at <= ?",
                            userId, operation, key, Timestamp.from(Instant.now()));
                }
                Instant now = Instant.now();
                try {
                    jdbc.update("INSERT INTO receipt_idempotency (user_id,operation,idempotency_key,request_hash,hash_version,created_at,expires_at) VALUES (?,?,?,?,1,?,?)",
                            userId, operation, key, hash, Timestamp.from(now), Timestamp.from(now.plus(7, ChronoUnit.DAYS)));
                } catch (DuplicateKeyException ex) { throw new ExistingKey(ex); }
                ReceiptResponse result = work.get();
                Instant completed = Instant.now();
                jdbc.update("UPDATE receipt_idempotency SET response_json=?, import_receipt_id=?, export_receipt_id=?, completed_at=?, expires_at=? WHERE user_id=? AND operation=? AND idempotency_key=?",
                        json(result), operation.equals("IMPORT") ? result.getReceiptId() : null,
                        operation.equals("EXPORT") ? result.getReceiptId() : null, Timestamp.from(completed),
                        Timestamp.from(completed.plus(7, ChronoUnit.DAYS)), userId, operation, key);
                return result;
            });
        } catch (ExistingKey ex) {
            // Read the winner only after the losing transaction has rolled back.
            return tx.execute(status -> jdbc.query("SELECT request_hash,response_json FROM receipt_idempotency WHERE user_id=? AND operation=? AND idempotency_key=? FOR UPDATE",
                    rs -> {
                        if (!rs.next()) throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Vui lòng thử lại cùng khóa");
                        if (!hash.equals(rs.getString(1))) throw new ResponseStatusException(HttpStatus.CONFLICT, "Idempotency-Key đã dùng với nội dung khác");
                        try { return mapper.readValue(rs.getString(2), ReceiptResponse.class); }
                        catch (Exception error) { throw new IllegalStateException("Cannot read receipt response", error); }
                    }, userId, operation, key));
        } catch (TransientDataAccessException ex) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Vui lòng thử lại cùng khóa", ex);
        }
    }

    String fingerprint(Object request) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(canonical(mapper.valueToTree(request)).getBytes(StandardCharsets.UTF_8)));
        } catch (Exception ex) { throw new IllegalStateException("Cannot fingerprint receipt", ex); }
    }

    private String canonical(JsonNode node) {
        if (node.isObject()) {
            TreeMap<String, String> fields = new TreeMap<>();
            node.fields().forEachRemaining(entry -> fields.put(entry.getKey(), canonical(entry.getValue())));
            return fields.entrySet().stream().map(entry -> json(entry.getKey()) + ":" + entry.getValue())
                    .collect(Collectors.joining(",", "{", "}"));
        }
        if (node.isArray()) {
            List<String> values = new ArrayList<>();
            node.forEach(value -> values.add(canonical(value)));
            return "[" + String.join(",", values) + "]";
        }
        if (node.isNumber()) return node.decimalValue().stripTrailingZeros().toPlainString();
        return node.toString();
    }

    private String json(Object value) {
        try { return mapper.writeValueAsString(value); }
        catch (Exception ex) { throw new IllegalStateException("Cannot serialize receipt", ex); }
    }

    private static class ExistingKey extends RuntimeException {
        ExistingKey(Throwable cause) { super(cause); }
    }
}
