-- Run ONLY in an isolated restored copy. Requires a clean, migrated schema named
-- migration_reference in the SAME disposable MySQL instance; USE the candidate DB.
-- Outputs metadata and SELECT statements, never row values or automatic repairs.
SET SESSION group_concat_max_len = 65535;

-- Export these five result sets for reference and candidate, then diff them.
SELECT table_name,column_name,ordinal_position,column_type,is_nullable,column_default,
       extra,character_set_name,collation_name
FROM information_schema.columns
WHERE table_schema=DATABASE() AND table_name <> 'flyway_schema_history'
ORDER BY table_name,ordinal_position;
SELECT table_name,index_name,non_unique,seq_in_index,column_name,sub_part,collation,
       index_type,is_visible,expression
FROM information_schema.statistics
WHERE table_schema=DATABASE() AND table_name <> 'flyway_schema_history'
ORDER BY table_name,index_name,seq_in_index;
SELECT table_name,constraint_name,constraint_type,enforced
FROM information_schema.table_constraints
WHERE table_schema=DATABASE() AND table_name <> 'flyway_schema_history'
ORDER BY table_name,constraint_name;
SELECT t.table_name,c.constraint_name,c.check_clause
FROM information_schema.check_constraints c
JOIN information_schema.table_constraints t
  ON c.constraint_schema=t.constraint_schema AND c.constraint_name=t.constraint_name
WHERE t.table_schema=DATABASE()
ORDER BY t.table_name,c.constraint_name;
SELECT table_name,constraint_name,column_name,ordinal_position,
       referenced_table_name,referenced_column_name
FROM information_schema.key_column_usage
WHERE table_schema=DATABASE() AND table_name <> 'flyway_schema_history'
ORDER BY table_name,constraint_name,ordinal_position;

-- Generate violation counts against the EXPECTED schema, including constraints
-- absent in the candidate. Review and execute the generated SELECTs on the copy.
-- A missing table/column or SQL error is a blocking mismatch, never a zero count.
SELECT CONCAT('SELECT ''', table_name, '.', column_name,
              ' NOT NULL'' AS rule, COUNT(*) AS violations FROM `',
              REPLACE(table_name,'`','``'), '` WHERE `',
              REPLACE(column_name,'`','``'), '` IS NULL;') AS preflight_sql
FROM information_schema.columns
WHERE table_schema='migration_reference' AND table_name <> 'flyway_schema_history'
  AND is_nullable='NO'
ORDER BY table_name,ordinal_position;

-- MySQL UNIQUE allows NULL in any component; omit those rows from duplicates.
SELECT CONCAT('SELECT ''',table_name,'.',constraint_name,
              ' duplicate groups'' AS rule, COUNT(*) AS violations FROM (SELECT 1 FROM `',
              REPLACE(table_name,'`','``'), '` WHERE ',
              GROUP_CONCAT(CONCAT('`',REPLACE(column_name,'`','``'),'` IS NOT NULL')
                           ORDER BY ordinal_position SEPARATOR ' AND '),
              ' GROUP BY ',
              GROUP_CONCAT(CONCAT('`',REPLACE(column_name,'`','``'),'`')
                           ORDER BY ordinal_position SEPARATOR ','),
              ' HAVING COUNT(*) > 1) AS duplicates;') AS preflight_sql
FROM information_schema.key_column_usage k
WHERE constraint_schema='migration_reference'
  AND table_name <> 'flyway_schema_history'
  AND EXISTS (SELECT 1 FROM information_schema.table_constraints t
              WHERE t.constraint_schema=k.constraint_schema AND t.table_name=k.table_name
                AND t.constraint_name=k.constraint_name
                AND t.constraint_type IN ('PRIMARY KEY','UNIQUE'))
GROUP BY table_name,constraint_name
ORDER BY table_name,constraint_name;

-- CHECK succeeds for TRUE or UNKNOWN; only FALSE is a violation.
-- MySQL 8.0.33 CHECK_CLAUSE escapes single quotes (including _utf8mb4 literals).
-- Decode that metadata escaping before emitting an executable expression.
SELECT CONCAT('SELECT ''',t.table_name,'.',c.constraint_name,
              ' CHECK'' AS rule, COUNT(*) AS violations FROM `',
              REPLACE(t.table_name,'`','``'),'` WHERE NOT (',
              REPLACE(c.check_clause,CONCAT(CHAR(92),CHAR(39)),CHAR(39)),');') AS preflight_sql
FROM information_schema.check_constraints c
JOIN information_schema.table_constraints t
  ON c.constraint_schema=t.constraint_schema AND c.constraint_name=t.constraint_name
WHERE t.table_schema='migration_reference'
ORDER BY t.table_name,c.constraint_name;

-- Detect orphans even if restore used FOREIGN_KEY_CHECKS=0 or the FK is absent.
SELECT CONCAT('SELECT ''',table_name,'.',constraint_name,
              ' FOREIGN KEY'' AS rule, COUNT(*) AS violations FROM `',
              REPLACE(table_name,'`','``'),'` AS child WHERE ',
              GROUP_CONCAT(CONCAT('child.`',REPLACE(column_name,'`','``'),'` IS NOT NULL')
                           ORDER BY ordinal_position SEPARATOR ' AND '),
              ' AND NOT EXISTS (SELECT 1 FROM `',REPLACE(referenced_table_name,'`','``'),
              '` AS parent WHERE ',
              GROUP_CONCAT(CONCAT('parent.`',REPLACE(referenced_column_name,'`','``'),
                                  '`=child.`',REPLACE(column_name,'`','``'),'`')
                           ORDER BY ordinal_position SEPARATOR ' AND '),');') AS preflight_sql
FROM information_schema.key_column_usage
WHERE constraint_schema='migration_reference' AND referenced_table_name IS NOT NULL
GROUP BY table_name,constraint_name,referenced_table_name
ORDER BY table_name,constraint_name;

SELECT CONCAT('SELECT ''',table_name,''' AS table_name, COUNT(*) AS row_count FROM `',
              REPLACE(table_name,'`','``'),'`;') AS row_count_sql
FROM information_schema.tables
WHERE table_schema=DATABASE() AND table_type='BASE TABLE'
  AND table_name <> 'flyway_schema_history'
ORDER BY table_name;
