package com.recall.app.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.sqlite.db.SupportSQLiteDatabase
import com.recall.app.scheduler.Ladder

@Database(
    entities = [
        SystemEntity::class,
        TopicEntity::class,
        ReviewEntity::class,
        DailyStatEntity::class,
        SettingEntity::class,
        ReadingUndoEntity::class
    ],
    version = 5,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun systemDao(): SystemDao
    abstract fun topicDao(): TopicDao
    abstract fun reviewDao(): ReviewDao
    abstract fun dailyStatDao(): DailyStatDao
    abstract fun settingDao(): SettingDao
    abstract fun readingUndoDao(): ReadingUndoDao

    companion object {
        private const val NAME = "recall.db"

        @Volatile
        private var instance: AppDatabase? = null

        fun getInstance(context: Context): AppDatabase =
            instance ?: synchronized(this) {
                instance ?: build(context.applicationContext).also { instance = it }
            }

        // Version 2 (drafts, one kind of topic) starts clean: a version 1 database is
        // dropped, not migrated. Later versions get no destructive fallback: 2 → 3 → 4 → 5
        // migrate in place.
        private fun build(context: Context): AppDatabase =
            Room.databaseBuilder(context, AppDatabase::class.java, NAME)
                .fallbackToDestructiveMigrationFrom(1)
                .addMigrations(MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5)
                .addCallback(SeedCallback)
                .build()

        private object SeedCallback : RoomDatabase.Callback() {
            // onOpen, not onCreate: onCreate does not run after a destructive upgrade.
            override fun onOpen(db: SupportSQLiteDatabase) {
                seed(db, "schema_version", "5")
                seed(db, "ladder_days", Ladder.intervals.joinToString(","))
            }

            private fun seed(db: SupportSQLiteDatabase, key: String, value: String) {
                db.execSQL(
                    "INSERT OR IGNORE INTO settings (`key`, value) VALUES (?, ?)",
                    arrayOf<Any>(key, value)
                )
            }
        }
    }
}
