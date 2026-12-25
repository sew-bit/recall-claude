package com.recall.app.data

/**
 * 2 → 3 adds subtopics: one nullable column and its index. The table is altered in place,
 * never rebuilt, because dropping `topics` would cascade-delete every review.
 * Kept free of Android types so a JVM test can run these statements on a real database.
 */
internal val MIGRATION_2_3_SQL: List<String> = listOf(
    "ALTER TABLE `topics` ADD COLUMN `parent_id` TEXT " +
        "REFERENCES `topics`(`id`) ON UPDATE NO ACTION ON DELETE SET NULL",
    "CREATE INDEX IF NOT EXISTS `index_topics_parent_id` ON `topics` (`parent_id`)",
    "UPDATE `settings` SET `value` = '3' WHERE `key` = 'schema_version'"
)
