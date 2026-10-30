package db.migration;

import org.flywaydb.core.api.migration.BaseJavaMigration;
import org.flywaydb.core.api.migration.Context;

import java.sql.SQLException;
import java.sql.Statement;

/** Validates legacy data before any DDL; never repairs business data automatically. */
public class V2__stock_and_receipt_constraints extends BaseJavaMigration {
    @Override
    public void migrate(Context context) throws Exception {
        try (Statement statement = context.getConnection().createStatement()) {
            requireEmpty(statement, "SELECT id, stock FROM products WHERE stock < 0",
                    "Negative stock exists; review products before retrying migration");
            requireEmpty(statement,
                    "SELECT code, COUNT(*) FROM import_receipts WHERE code IS NOT NULL GROUP BY code HAVING COUNT(*) > 1",
                    "Duplicate import receipt codes exist; review legacy data before retrying migration");
            requireEmpty(statement,
                    "SELECT code, COUNT(*) FROM export_receipts WHERE code IS NOT NULL GROUP BY code HAVING COUNT(*) > 1",
                    "Duplicate export receipt codes exist; review legacy data before retrying migration");
            statement.execute("ALTER TABLE products ADD CONSTRAINT ck_products_stock_nonnegative CHECK (stock >= 0)");
            statement.execute("ALTER TABLE import_receipts ADD CONSTRAINT uk_import_receipts_code UNIQUE (code)");
            statement.execute("ALTER TABLE export_receipts ADD CONSTRAINT uk_export_receipts_code UNIQUE (code)");
            // findTransactionHistory / findTransactionHistoryPage: ORDER BY transaction_date DESC.
            statement.execute("CREATE INDEX ix_stock_transactions_date ON stock_transactions (transaction_date)");
            // ProductService uses existsByProductId when updating/deleting a product.
            statement.execute("CREATE INDEX ix_stock_transactions_product ON stock_transactions (product_id)");
        }
    }

    private void requireEmpty(Statement statement, String query, String message) throws SQLException {
        try (var rows = statement.executeQuery(query)) {
            if (rows.next()) {
                throw new SQLException(message + ". Preflight query: " + query);
            }
        }
    }
}
