package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        SubjectEntity::class,
        StudyTopicEntity::class,
        StudyBlockEntity::class,
        StudiedTopicLogEntity::class,
        ReviewScheduleEntity::class
    ],
    version = 2,
    exportSchema = false
)
@TypeConverters(PlanTypeConverters::class)
abstract class PlanDatabase : RoomDatabase() {
    abstract fun subjectDao(): SubjectDao
    abstract fun studyTopicDao(): StudyTopicDao
    abstract fun studyBlockDao(): StudyBlockDao
    abstract fun studiedTopicLogDao(): StudiedTopicLogDao
    abstract fun reviewScheduleDao(): ReviewScheduleDao

    companion object {
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `study_topics` (
                        `id` TEXT NOT NULL,
                        `subjectId` TEXT,
                        `subjectName` TEXT NOT NULL,
                        `subjectColorHex` INTEGER NOT NULL,
                        `title` TEXT NOT NULL,
                        `phase` TEXT NOT NULL DEFAULT 'FIRST_ROUND_IN_PROGRESS',
                        `firstRoundCompletedAtMillis` INTEGER,
                        `firstRoundCompletedDateIso` TEXT,
                        `reviewOffsetsCsv` TEXT NOT NULL DEFAULT '1,3,7,40,90',
                        `createdAtMillis` INTEGER NOT NULL,
                        `updatedAtMillis` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_study_topics_subjectId` ON `study_topics` (`subjectId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_study_topics_phase` ON `study_topics` (`phase`)")
                db.execSQL("ALTER TABLE `study_blocks` ADD COLUMN `topicId` TEXT")
                db.execSQL("ALTER TABLE `study_blocks` ADD COLUMN `isContinuation` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `studied_topic_logs` ADD COLUMN `topicId` TEXT")
                db.execSQL("ALTER TABLE `review_schedules` ADD COLUMN `topicId` TEXT")
                db.execSQL("ALTER TABLE `review_schedules` ADD COLUMN `stageOffsetsCsv` TEXT NOT NULL DEFAULT '1,3,7,40,90'")
                db.execSQL("ALTER TABLE `review_schedules` ADD COLUMN `anchoredAtMillis` INTEGER")
            }
        }

        @Volatile
        private var INSTANCE: PlanDatabase? = null

        fun getInstance(context: Context): PlanDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    PlanDatabase::class.java,
                    "plan_study_database.db"
                )
                    .addMigrations(MIGRATION_1_2)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
