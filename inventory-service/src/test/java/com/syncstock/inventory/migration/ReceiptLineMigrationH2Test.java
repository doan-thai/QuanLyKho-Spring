package com.syncstock.inventory.migration;

import org.h2.jdbcx.JdbcDataSource;
import javax.sql.DataSource;

class ReceiptLineMigrationH2Test extends ReceiptLineMigrationContract {
    @Override
    protected DataSource dataSource() {
        var source = new JdbcDataSource();
        source.setURL("jdbc:h2:mem:receipt_links_" + java.util.UUID.randomUUID()
                + ";MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1");
        source.setUser("sa");
        return source;
    }
}
