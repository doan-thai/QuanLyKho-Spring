-- Shared bootstrap transaction lock; no uniqueness restriction on users.role.
CREATE TABLE admin_bootstrap_lock (
    id INT NOT NULL PRIMARY KEY
) ENGINE=InnoDB;
INSERT INTO admin_bootstrap_lock (id) VALUES (1);
