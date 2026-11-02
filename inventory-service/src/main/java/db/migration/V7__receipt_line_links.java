package db.migration;

import org.flywaydb.core.api.migration.BaseJavaMigration;
import org.flywaydb.core.api.migration.Context;

import java.sql.Connection;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.logging.Logger;
import java.util.regex.Pattern;

public class V7__receipt_line_links extends BaseJavaMigration {
    private static final Logger LOG = Logger.getLogger(V7__receipt_line_links.class.getName());
    private record Header(Integer supplierId, LocalDateTime date, String text) {}

    @Override
    public void migrate(Context context) throws Exception {
        Connection connection = context.getConnection();
        // Do not overwrite a manually prepared or partially migrated schema.
        for (String column : new String[]{"import_receipt_id", "export_receipt_id", "line_number"}) {
            try (var columns = connection.getMetaData().getColumns(connection.getCatalog(), null,
                    "stock_transactions", column)) {
                if (columns.next()) throw new SQLException("stock_transactions." + column
                        + " already exists; review schema before migration");
            }
        }
        try (var sql = connection.createStatement()) {
            sql.execute("ALTER TABLE stock_transactions ADD COLUMN import_receipt_id INT NULL");
            sql.execute("ALTER TABLE stock_transactions ADD COLUMN export_receipt_id INT NULL");
            sql.execute("ALTER TABLE stock_transactions ADD COLUMN line_number INT NULL");
        }
        backfill(connection, true);
        backfill(connection, false);
        try (var sql = connection.createStatement()) {
            sql.execute("ALTER TABLE stock_transactions ADD CONSTRAINT fk_stock_import_receipt "
                    + "FOREIGN KEY (import_receipt_id) REFERENCES import_receipts(id)");
            sql.execute("ALTER TABLE stock_transactions ADD CONSTRAINT fk_stock_export_receipt "
                    + "FOREIGN KEY (export_receipt_id) REFERENCES export_receipts(id)");
            sql.execute("ALTER TABLE stock_transactions ADD CONSTRAINT uk_stock_import_line UNIQUE (import_receipt_id,line_number)");
            sql.execute("ALTER TABLE stock_transactions ADD CONSTRAINT uk_stock_export_line UNIQUE (export_receipt_id,line_number)");
            sql.execute("""
                    ALTER TABLE stock_transactions ADD CONSTRAINT ck_stock_receipt_link CHECK (
                        (import_receipt_id IS NULL AND export_receipt_id IS NULL AND line_number IS NULL)
                        OR (transaction_type='IMPORT' AND import_receipt_id IS NOT NULL
                            AND export_receipt_id IS NULL AND line_number IS NOT NULL AND line_number > 0)
                        OR (transaction_type='EXPORT' AND export_receipt_id IS NOT NULL
                            AND import_receipt_id IS NULL AND line_number IS NOT NULL AND line_number > 0))
                    """);
            try (var rows = sql.executeQuery("SELECT COUNT(*) FROM stock_transactions WHERE line_number IS NULL")) {
                rows.next();
                LOG.info("Receipt line migration: " + rows.getLong(1)
                        + " legacy lines remain unlinked; reconcile before automatic reversal. "
                        + "Query: SELECT id FROM stock_transactions WHERE line_number IS NULL");
            }
        }
    }

    private void backfill(Connection connection, boolean imports) throws SQLException {
        String kind = imports ? "import" : "export";
        String prefix = imports ? "Nhập theo phiếu " : "Xuất theo phiếu ";
        Pattern pattern = Pattern.compile("^" + prefix + "([1-9][0-9]*)(?: - .*)?$", Pattern.DOTALL);
        Map<Integer, Header> headers = new HashMap<>();
        try (var sql = connection.createStatement(); var rows = sql.executeQuery("SELECT id,"
                + (imports ? "supplier_id" : "NULL") + "," + kind + "_date,"
                + (imports ? "note" : "reason") + " FROM " + kind + "_receipts")) {
            while (rows.next()) headers.put(rows.getInt(1), new Header(rows.getObject(2, Integer.class),
                    rows.getTimestamp(3).toLocalDateTime(), rows.getString(4)));
        }
        Map<Integer, Integer> ordinals = new HashMap<>();
        try (var sql = connection.createStatement();
             var rows = sql.executeQuery("SELECT id,note,supplier_id,transaction_date FROM stock_transactions "
                     + "WHERE transaction_type='" + kind.toUpperCase(java.util.Locale.ROOT) + "' ORDER BY id");
             var update = connection.prepareStatement("UPDATE stock_transactions SET " + kind
                     + "_receipt_id=?,line_number=? WHERE id=?")) {
            while (rows.next()) {
                String note = rows.getString(2);
                var match = pattern.matcher(note == null ? "" : note);
                if (!match.matches()) continue;
                int receiptId;
                try { receiptId = Integer.parseInt(match.group(1)); }
                catch (NumberFormatException ignored) { continue; }
                Header header = headers.get(receiptId);
                if (header == null || !Objects.equals(header.supplierId(), rows.getObject(3, Integer.class))
                        || !header.date().equals(rows.getTimestamp(4).toLocalDateTime())) continue;
                String text = header.text() == null ? "" : header.text().trim();
                String base = prefix + receiptId;
                String expected = text.isBlank() ? base : base + " - " + text;
                // Empty export reasons were stored as "Xuất kho", but their line had no suffix.
                if (!note.equals(expected) && !( !imports && text.equals("Xuất kho") && note.equals(base))) continue;
                update.setInt(1, receiptId);
                // Legacy order is reconstructed from row IDs; original request order is unavailable.
                update.setInt(2, ordinals.merge(receiptId, 1, Integer::sum));
                update.setInt(3, rows.getInt(1));
                update.executeUpdate();
            }
        }
    }
}
