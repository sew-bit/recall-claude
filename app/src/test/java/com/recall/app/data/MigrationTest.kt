package com.recall.app.data

import java.sql.Connection
import java.sql.DriverManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Runs the shipped 2 → 3 statements on a real SQLite database holding version 2 data. */
class MigrationTest {

    private fun Connection.run(vararg statements: String) {
        createStatement().use { s -> statements.forEach { s.execute(it) } }
    }

    private fun Connection.rows(query: String): List<List<String?>> =
        createStatement().use { s ->
            s.executeQuery(query).use { result ->
                val width = result.metaData.columnCount
                buildList {
                    while (result.next()) add((1..width).map { result.getString(it) })
                }
            }
        }

    /** The tables as Room 2.6 created them for version 2, with one reviewed topic. */
    private fun versionTwo(): Connection {
        val db = DriverManager.getConnection("jdbc:sqlite::memory:")
        db.run(
            "PRAGMA foreign_keys = ON",
            "CREATE TABLE `systems` (`id` TEXT NOT NULL, `name` TEXT NOT NULL, " +
                "`sort_order` INTEGER NOT NULL, PRIMARY KEY(`id`))",
            "CREATE TABLE `topics` (`id` TEXT NOT NULL, `title` TEXT NOT NULL, " +
                "`system_id` TEXT, `note` TEXT, `rung` INTEGER NOT NULL DEFAULT 1, " +
                "`next_due` TEXT, `activated_on` TEXT, `archived_at` INTEGER, " +
                "`created_at` INTEGER NOT NULL, PRIMARY KEY(`id`), FOREIGN KEY(`system_id`) " +
                "REFERENCES `systems`(`id`) ON UPDATE NO ACTION ON DELETE RESTRICT)",
            "CREATE INDEX `index_topics_next_due` ON `topics` (`next_due`)",
            "CREATE INDEX `index_topics_system_id` ON `topics` (`system_id`)",
            "CREATE TABLE `reviews` (`id` TEXT NOT NULL, `topic_id` TEXT NOT NULL, " +
                "`action` TEXT NOT NULL, `from_rung` INTEGER, `due_date` TEXT NOT NULL, " +
                "`done_at` INTEGER NOT NULL, PRIMARY KEY(`id`), FOREIGN KEY(`topic_id`) " +
                "REFERENCES `topics`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE)",
            "CREATE TABLE `settings` (`key` TEXT NOT NULL, `value` TEXT NOT NULL, " +
                "PRIMARY KEY(`key`))",
            "INSERT INTO `systems` VALUES ('s', 'Cardio', 1)",
            "INSERT INTO `topics` VALUES ('a', 'Valves', 's', 'n', 3, '2027-01-02', " +
                "'2026-12-01', NULL, 5)",
            "INSERT INTO `topics` VALUES ('d', 'Draft', NULL, NULL, 1, NULL, NULL, NULL, 6)",
            "INSERT INTO `reviews` VALUES ('r', 'a', 'DONE', 2, '2026-12-20', 7)",
            "INSERT INTO `settings` VALUES ('schema_version', '2')"
        )
        return db
    }

    @Test
    fun migrationKeepsEveryRowAndAddsAnEmptyParent() {
        versionTwo().use { db ->
            val topics = db.rows("SELECT * FROM topics ORDER BY id")
            val reviews = db.rows("SELECT * FROM reviews")

            db.run(*MIGRATION_2_3_SQL.toTypedArray())

            assertEquals(topics.map { it + null }, db.rows("SELECT * FROM topics ORDER BY id"))
            assertEquals(reviews, db.rows("SELECT * FROM reviews"))
            assertEquals(
                listOf(listOf<String?>("3")),
                db.rows("SELECT value FROM settings WHERE `key` = 'schema_version'")
            )
            assertEquals(emptyList<List<String?>>(), db.rows("PRAGMA foreign_key_check"))
            assertEquals(
                listOf(listOf<String?>("index_topics_parent_id")),
                db.rows(
                    "SELECT name FROM sqlite_master WHERE type = 'index' " +
                        "AND name = 'index_topics_parent_id'"
                )
            )
        }
    }

    @Test
    fun deletingAMigratedParentUnlinksTheChildAndKeepsItsHistory() {
        versionTwo().use { db ->
            db.run(*MIGRATION_2_3_SQL.toTypedArray())
            db.run(
                "UPDATE topics SET parent_id = 'd' WHERE id = 'a'",
                "DELETE FROM topics WHERE id = 'd'"
            )

            assertEquals(
                listOf(listOf("a", null)),
                db.rows("SELECT id, parent_id FROM topics")
            )
            assertEquals(listOf(listOf<String?>("r")), db.rows("SELECT id FROM reviews"))
        }
    }

    @Test
    fun versionFourClearsParentDatesButKeepsHistory() {
        versionTwo().use { db ->
            db.run(*MIGRATION_2_3_SQL.toTypedArray())
            db.run("UPDATE topics SET parent_id = 'a' WHERE id = 'd'")

            db.run(*MIGRATION_3_4_SQL.toTypedArray())

            assertEquals(
                listOf(
                    listOf("a", null, null, "1", "0"),
                    listOf("d", null, null, "1", "0")
                ),
                db.rows(
                    "SELECT id, activated_on, next_due, rung, is_quick FROM topics ORDER BY id"
                )
            )
            assertEquals(listOf(listOf<String?>("r")), db.rows("SELECT id FROM reviews"))
            assertEquals(emptyList<List<String?>>(), db.rows("PRAGMA foreign_key_check"))
        }
    }

    @Test
    fun versionFourLeavesStandaloneDatesAlone() {
        versionTwo().use { db ->
            db.run(*MIGRATION_2_3_SQL.toTypedArray())
            db.run(*MIGRATION_3_4_SQL.toTypedArray())

            assertEquals(
                listOf(listOf<String?>("a", "2026-12-01", "2027-01-02", "3")),
                db.rows("SELECT id, activated_on, next_due, rung FROM topics WHERE id = 'a'")
            )
            db.run(
                "INSERT INTO reading_undo VALUES ('a', 'PASS', 'r', 2, '2026-12-20', 3, " +
                    "'2027-01-02', 7)",
                "DELETE FROM topics WHERE id = 'a'"
            )
            assertEquals(emptyList<List<String?>>(), db.rows("SELECT * FROM reading_undo"))
        }
    }

    @Test
    fun versionFiveAddsReadingColumnsAndStartsUnfinishedQuickReadings() {
        versionTwo().use { db ->
            db.run(*MIGRATION_2_3_SQL.toTypedArray())
            db.run(*MIGRATION_3_4_SQL.toTypedArray())
            db.run("UPDATE topics SET is_quick = 1, activated_on = NULL, next_due = NULL")
            val before = db.rows("SELECT id FROM topics ORDER BY id")

            db.run(*MIGRATION_4_5_SQL.toTypedArray())

            assertEquals(before, db.rows("SELECT id FROM topics ORDER BY id"))
            val rows = db.rows("SELECT started_on, postponed_until, due_anchor FROM topics")
            assertTrue(rows.all { it[0] != null && it[1] == null && it[2] == null })
            assertEquals(
                listOf(listOf("5")),
                db.rows("SELECT value FROM settings WHERE `key` = 'schema_version'")
            )
        }
    }
}
