package cleaninglady.core.database

import app.cash.sqldelight.db.QueryResult
import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import cleaninglady.core.database.db.CleaningLadyDatabase
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * A database made at version 1 and migrated with the .sqm files ends up with the same schema as a new one made
 * from the .sq files: tables and views, columns (type, NOT NULL, default, key), indexes and foreign keys. Catches a .sq
 * change shipped without its migration, which a user's existing database would never get.
 */
class MigrationTest {
    private val migrated = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
    private val fresh = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)

    @AfterTest
    fun tearDown() {
        migrated.close()
        fresh.close()
    }

    @Test
    fun migratingFromVersion1GivesTheCurrentSchema() {
        VERSION_1.split(";").map { it.trim() }.filter { it.isNotEmpty() }.forEach { migrated.execute(null, it, 0) }
        CleaningLadyDatabase.Schema.migrate(migrated, 1, CleaningLadyDatabase.Schema.version)
        CleaningLadyDatabase.Schema.create(fresh)

        assertEquals(schema(fresh), schema(migrated))
    }

    /** Version 9 -> 10 reads each classification's origin from the text its model column held. */
    @Test
    fun theOriginIsTakenFromTheModelText() {
        VERSION_1.split(";").map { it.trim() }.filter { it.isNotEmpty() }.forEach { migrated.execute(null, it, 0) }
        CleaningLadyDatabase.Schema.migrate(migrated, 1, 9)
        listOf("a" to "qwen3:4b", "b" to "none (no text in the image)", "c" to "none (an ebook file)", "d" to "none (picked by hand, no text)").forEach { (sha, model) ->
            migrated.execute(
                null,
                "INSERT INTO classification (sha256, type, reason, found_dates, model, source_method, classified_at) VALUES ('$sha', 'INVOICE', '', '', '$model', 'NONE', 1)",
                0,
            )
        }
        CleaningLadyDatabase.Schema.migrate(migrated, 9, CleaningLadyDatabase.Schema.version)
        assertEquals(
            listOf("a MODEL", "b PHOTO_WITHOUT_TEXT", "c FILE_FORMAT", "d BY_HAND"),
            rows(migrated, "SELECT sha256 || ' ' || origin FROM classification ORDER BY sha256"),
        )
    }

    /** Version 10 -> 11 stores each text's length and whether it has readable text, from the text already there. */
    @Test
    fun theLengthAndReadableTextAreFilledInForTextAlreadyThere() {
        VERSION_1.split(";").map { it.trim() }.filter { it.isNotEmpty() }.forEach { migrated.execute(null, it, 0) }
        CleaningLadyDatabase.Schema.migrate(migrated, 1, 10)
        listOf("a" to "Faktura 12", "b" to " \t\r\n ", "c" to "", "d" to "zażółć 😀").forEach { (sha, text) ->
            migrated.execute(null, "INSERT INTO extracted_text (sha256, method, text, extracted_at) VALUES ('$sha', 'PDF_TEXT_LAYER', ?, 1)", 1) {
                bindString(0, text)
            }
        }
        CleaningLadyDatabase.Schema.migrate(migrated, 10, CleaningLadyDatabase.Schema.version)
        assertEquals(
            listOf("a 10 1", "b 5 0", "c 0 0", "d 8 1"),
            rows(migrated, "SELECT sha256 || ' ' || chars || ' ' || has_text FROM extracted_text ORDER BY sha256"),
        )
    }

    /** Every table's and view's columns, foreign keys and indexes, in a form that doesn't depend on how the DDL was written. */
    private fun schema(driver: SqlDriver): Map<String, List<String>> =
        rows(driver, "SELECT type || ' ' || name FROM sqlite_master WHERE type IN ('table', 'view') AND name NOT LIKE 'sqlite_%' ORDER BY name").associateWith { entry ->
            val table = entry.substringAfter(' ')
            rows(driver, "SELECT name || ' ' || type || ' notnull=' || \"notnull\" || ' default=' || IFNULL(dflt_value, '-') || ' pk=' || pk FROM pragma_table_info('$table') ORDER BY name") +
                rows(driver, "SELECT 'fk ' || \"from\" || ' -> ' || \"table\" || '(' || IFNULL(\"to\", '') || ') on delete ' || on_delete FROM pragma_foreign_key_list('$table') ORDER BY \"from\"") +
                rows(driver, "SELECT 'index ' || il.name || ' unique=' || il.\"unique\" || ' (' || (SELECT group_concat(name, ',') FROM pragma_index_info(il.name)) || ')' FROM pragma_index_list('$table') il ORDER BY il.name")
                    // Names of automatic indexes (UNIQUE constraints) depend on their order in the table only.
                    .map { it.replace(Regex("sqlite_autoindex_\\w+"), "auto") }.sorted()
        }

    private fun rows(driver: SqlDriver, sql: String): List<String> = driver.executeQuery(null, sql, { cursor ->
        val out = mutableListOf<String>()
        while (cursor.next().value) out += cursor.getString(0)!!
        QueryResult.Value(out)
    }, 0).value

    private companion object {
        /** The schema of version 1, before 1.sqm: folders, scans and files. Never change it: it is what old databases hold. */
        const val VERSION_1 = """
CREATE TABLE folder (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    path TEXT NOT NULL UNIQUE,
    include_subfolders INTEGER NOT NULL,
    include_hidden INTEGER NOT NULL,
    added_at INTEGER NOT NULL
);
CREATE TABLE scan (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    folder_id INTEGER NOT NULL REFERENCES folder(id) ON DELETE CASCADE,
    started_at INTEGER NOT NULL,
    finished_at INTEGER,
    status TEXT NOT NULL,
    files_found INTEGER NOT NULL DEFAULT 0,
    bytes_found INTEGER NOT NULL DEFAULT 0,
    files_hashed INTEGER NOT NULL DEFAULT 0,
    files_unchanged INTEGER NOT NULL DEFAULT 0,
    files_new INTEGER NOT NULL DEFAULT 0,
    files_changed INTEGER NOT NULL DEFAULT 0,
    files_removed INTEGER NOT NULL DEFAULT 0,
    errors INTEGER NOT NULL DEFAULT 0,
    error_message TEXT
);
CREATE INDEX scan_folder ON scan(folder_id, id);
CREATE TABLE file (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    folder_id INTEGER NOT NULL REFERENCES folder(id) ON DELETE CASCADE,
    rel_path TEXT NOT NULL,
    size INTEGER NOT NULL,
    modified_at INTEGER NOT NULL,
    sha256 TEXT,
    detected_type TEXT,
    ext_mismatch INTEGER NOT NULL DEFAULT 0,
    error TEXT,
    first_seen_scan_id INTEGER NOT NULL,
    last_seen_scan_id INTEGER NOT NULL,
    UNIQUE (folder_id, rel_path)
);
CREATE INDEX file_sha256 ON file(sha256);
CREATE INDEX file_last_seen ON file(folder_id, last_seen_scan_id)
"""
    }
}
