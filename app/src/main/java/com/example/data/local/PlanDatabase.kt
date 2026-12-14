package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters

@Database(
    entities = [
        SubjectEntity::class,
        StudyBlockEntity::class,
        StudiedTopicLogEntity::class,
        ReviewScheduleEntity::class
    ],
    version = 1,
    exportSchema = false
)
@TypeConverters(PlanTypeConverters::class)
abstract class PlanDatabase : RoomDatabase() {
    abstract fun subjectDao(): SubjectDao
    abstract fun studyBlockDao(): StudyBlockDao
    abstract fun studiedTopicLogDao(): StudiedTopicLogDao
    abstract fun reviewScheduleDao(): ReviewScheduleDao

    companion object {
        @Volatile
        private var INSTANCE: PlanDatabase? = null

        fun getInstance(context: Context): PlanDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    PlanDatabase::class.java,
                    "plan_study_database.db"
                ).build().also { INSTANCE = it }
            }
        }
    }
}
