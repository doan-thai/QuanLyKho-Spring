package db.migration;

import org.flywaydb.core.api.migration.BaseJavaMigration;
import org.flywaydb.core.api.migration.Context;
import java.sql.SQLException;

public class V6__product_sku extends BaseJavaMigration {
    @Override
    public void migrate(Context context) throws Exception {
        var connection = context.getConnection();
        // Refuse unexpected existing SKU data instead of overwriting it.
        try (var columns = connection.getMetaData().getColumns(connection.getCatalog(), null, "products", "sku")) {
            if (columns.next()) throw new SQLException("products.sku already exists; review schema before migration");
        }
        try (var sql = connection.createStatement()) {
            sql.execute("ALTER TABLE products ADD COLUMN sku VARCHAR(64) NULL");
            sql.executeUpdate("UPDATE products SET sku = CONCAT('SP-', id)");
            try (var rows = sql.executeQuery("SELECT COUNT(*) FROM products WHERE sku IS NULL OR NOT REGEXP_LIKE(sku, '^[A-Z0-9][A-Z0-9._-]{0,63}$', 'c')")) {
                rows.next();
                if (rows.getLong(1) != 0) throw new SQLException("Invalid SKU backfill; review products");
            }
            try (var rows = sql.executeQuery("SELECT sku FROM products GROUP BY sku HAVING COUNT(*) > 1")) {
                if (rows.next()) throw new SQLException("Duplicate SKU backfill; review products");
            }
            sql.execute("ALTER TABLE products MODIFY COLUMN sku VARCHAR(64) NOT NULL");
            sql.execute("ALTER TABLE products ADD CONSTRAINT uk_products_sku UNIQUE (sku)");
            sql.execute("ALTER TABLE products ADD CONSTRAINT ck_products_sku_format CHECK (REGEXP_LIKE(sku, '^[A-Z0-9]', 'c') AND NOT REGEXP_LIKE(sku, '[^A-Z0-9._-]', 'c'))");
        }
    }
}
