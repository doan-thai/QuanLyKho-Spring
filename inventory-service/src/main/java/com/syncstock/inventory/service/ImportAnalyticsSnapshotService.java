package com.syncstock.inventory.service;

import com.syncstock.common.time.BusinessTime;
import com.syncstock.inventory.dto.ImportAnalyticsSnapshot;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Objects;
import java.util.regex.Pattern;

import static org.springframework.http.HttpStatus.CONFLICT;

@Service
@RequiredArgsConstructor
public class ImportAnalyticsSnapshotService {
    private final JdbcTemplate jdbc;
    private final com.fasterxml.jackson.databind.ObjectMapper mapper;
    private static final Pattern RECEIPT_NOTE = Pattern.compile("^Nhập theo phiếu ([1-9][0-9]*)(?: - .*)?$", Pattern.DOTALL);

    private record Header(int id, Integer supplierId, LocalDateTime date) {}

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public ImportAnalyticsSnapshot snapshot() {
        var asOf = BusinessTime.now();
        var headers = jdbc.query("SELECT id,supplier_id,import_date FROM import_receipts ORDER BY id",
                (rs, n) -> new Header(rs.getInt(1), rs.getObject(2, Integer.class), rs.getTimestamp(3).toLocalDateTime()));
        var byId = new HashMap<Integer, Header>();
        headers.forEach(h -> byId.put(h.id(), h));
        var amounts = new HashMap<Integer, BigDecimal>();
        jdbc.query("SELECT id,supplier_id,transaction_date,quantity,unit_price,note FROM stock_transactions WHERE transaction_type='IMPORT' ORDER BY id",
                (org.springframework.jdbc.core.RowCallbackHandler) rs -> {
                    String note = rs.getString("note");
                    var matcher = RECEIPT_NOTE.matcher(note == null ? "" : note);
                    if (!matcher.matches()) throw invalid("Unlinked import line", rs.getInt("id"));
                    int id;
                    try { id = Integer.parseInt(matcher.group(1)); }
                    catch (NumberFormatException ex) { throw invalid("Invalid receipt reference", rs.getInt("id")); }
                    var header = byId.get(id);
                    if (header == null || !Objects.equals(header.supplierId(), rs.getObject("supplier_id", Integer.class))
                            || !header.date().equals(rs.getTimestamp("transaction_date").toLocalDateTime())) {
                        throw invalid("Inconsistent import line", rs.getInt("id"));
                    }
                    int quantity = rs.getInt("quantity");
                    BigDecimal price = rs.getBigDecimal("unit_price");
                    if (quantity <= 0 || price == null || price.signum() < 0) throw invalid("Invalid import amount", id);
                    amounts.merge(id, price.multiply(BigDecimal.valueOf(quantity)), BigDecimal::add);
                });
        var receipts = new ArrayList<ImportAnalyticsSnapshot.Receipt>();
        for (var h : headers) {
            if (!amounts.containsKey(h.id())) throw invalid("Receipt has no recoverable lines", h.id());
            if (h.supplierId() != null) {
                if (h.supplierId() <= 0 || h.date().isAfter(asOf)) throw invalid("Invalid receipt", h.id());
                // Event dates use second precision on the existing wire contract.
                receipts.add(new ImportAnalyticsSnapshot.Receipt(h.id(), h.supplierId(), amounts.get(h.id()),
                        h.date().truncatedTo(ChronoUnit.SECONDS)));
            }
        }
        // A queued/replayed event must agree with the durable line amounts. In particular,
        // do not silently repair historical price-rounding differences by counting both.
        jdbc.query("SELECT receipt_id,payload FROM inventory_outbox WHERE event_type='IMPORT_COMPLETED'",
                (org.springframework.jdbc.core.RowCallbackHandler) rs -> {
                    int id = rs.getInt(1);
                    try {
                        var event = mapper.readValue(rs.getString(2), com.syncstock.inventory.event.ImportCompletedEvent.class);
                        var h = byId.get(id);
                        if (h == null || !Objects.equals(event.getReceiptId(), id)
                                || !Objects.equals(h.supplierId(), event.getSupplierId())
                                || event.getTotalImportAmount() == null
                                || amounts.get(id).compareTo(event.getTotalImportAmount()) != 0
                                || !h.date().truncatedTo(ChronoUnit.SECONDS).equals(event.getImportDate())) {
                            throw invalid("Outbox disagrees with stored receipt", id);
                        }
                    } catch (com.fasterxml.jackson.core.JsonProcessingException ex) {
                        throw invalid("Unreadable outbox receipt", id);
                    }
                });
        return new ImportAnalyticsSnapshot(asOf, receipts);
    }

    private ResponseStatusException invalid(String reason, int id) {
        return new ResponseStatusException(CONFLICT, reason + " #" + id + "; reconcile source before rebuild");
    }
}
