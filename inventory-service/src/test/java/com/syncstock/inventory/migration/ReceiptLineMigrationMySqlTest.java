package com.syncstock.inventory.migration;

import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import javax.sql.DataSource;

@Testcontainers
class ReceiptLineMigrationMySqlTest extends ReceiptLineMigrationContract {
    @Container
    static MySQLContainer<?> mysql = new MySQLContainer<>("mysql:8.0.33");

    @Override
    protected DataSource dataSource() {
        return new DriverManagerDataSource(mysql.getJdbcUrl(), mysql.getUsername(), mysql.getPassword());
    }
}
