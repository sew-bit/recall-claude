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

/**
 * 3 → 4: the Quick flag, the undo table, and no dates on topics that have subtopics.
 * Their history rows are kept.
 */
internal val MIGRATION_3_4_SQL: List<String> = listOf(
    "ALTER TABLE `topics` ADD COLUMN `is_quick` INTEGER NOT NULL DEFAULT 0",
    "CREATE TABLE IF NOT EXISTS `reading_undo` (`topic_id` TEXT NOT NULL, " +
        "`action` TEXT NOT NULL, `review_id` TEXT, `before_rung` INTEGER NOT NULL, " +
        "`before_due` TEXT NOT NULL, `after_rung` INTEGER NOT NULL, `after_due` TEXT NOT NULL, " +
        "`acted_at` INTEGER NOT NULL, PRIMARY KEY(`topic_id`), FOREIGN KEY(`topic_id`) " +
        "REFERENCES `topics`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
    "UPDATE `topics` SET `activated_on` = NULL, `next_due` = NULL, `rung` = 1 " +
        "WHERE `id` IN (SELECT `parent_id` FROM `topics` WHERE `parent_id` IS NOT NULL)",
    "UPDATE `settings` SET `value` = '4' WHERE `key` = 'schema_version'"
)
