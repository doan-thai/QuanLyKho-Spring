-- Consumers share this gate; rebuilds take it exclusively across all replicas.
CREATE TABLE supplier_analytics_control (
    id INT NOT NULL PRIMARY KEY
) ENGINE=InnoDB;
INSERT INTO supplier_analytics_control (id) VALUES (1);

CREATE TABLE supplier_import_contributions (
    receipt_id INT NOT NULL PRIMARY KEY,
    supplier_id INT NOT NULL,
    total_import_amount DECIMAL(18,2) NOT NULL,
    import_date DATETIME(6) NOT NULL
) ENGINE=InnoDB;

-- Staging data is replaced, never added to the live totals. No runtime DDL/TRUNCATE.
CREATE TABLE supplier_import_stage (
    receipt_id INT NOT NULL PRIMARY KEY,
    supplier_id INT NOT NULL,
    total_import_amount DECIMAL(18,2) NOT NULL,
    import_date DATETIME(6) NOT NULL
) ENGINE=InnoDB;
CREATE TABLE supplier_analytics_stage (
    supplier_id INT NOT NULL PRIMARY KEY,
    total_transactions INT NOT NULL,
    total_import_value DECIMAL(18,2) NOT NULL,
    last_transaction_at DATETIME(6) NULL
) ENGINE=InnoDB;

-- Previous generation retained for maintenance rollback/audit; no supplier metadata.
CREATE TABLE supplier_analytics_previous (
    supplier_id INT NOT NULL PRIMARY KEY,
    total_transactions INT NOT NULL,
    total_import_value DECIMAL(18,2) NOT NULL,
    reliability_score DECIMAL(18,2) NOT NULL,
    last_transaction_at DATETIME(6) NULL
) ENGINE=InnoDB;
CREATE TABLE supplier_import_previous (
    receipt_id INT NOT NULL PRIMARY KEY,
    supplier_id INT NOT NULL,
    total_import_amount DECIMAL(18,2) NOT NULL,
    import_date DATETIME(6) NOT NULL
) ENGINE=InnoDB;
CREATE TABLE supplier_processed_previous (
    receipt_id INT NOT NULL PRIMARY KEY,
    processed_at DATETIME(6) NOT NULL
) ENGINE=InnoDB;
