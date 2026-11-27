package com.example.export.db

import android.content.Context
import androidx.annotation.VisibleForTesting
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [ExportJobEntity::class],
    version = 1,
    exportSchema = false
)
abstract class ExportQueueDatabase : RoomDatabase() {
    abstract fun exportJobDao(): ExportJobDao

    companion object {
        private const val DB_NAME = "clip_farm_export_queue.db"

        @Volatile
        private var INSTANCE: ExportQueueDatabase? = null

        fun getInstance(context: Context): ExportQueueDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    ExportQueueDatabase::class.java,
                    DB_NAME
                )
                    .allowMainThreadQueries()
                    .fallbackToDestructiveMigration(true)
                    .build()
                    .also { INSTANCE = it }
            }
        }

        @VisibleForTesting
        fun resetForTests() {
            synchronized(this) {
                runCatching { INSTANCE?.close() }
                INSTANCE = null
            }
        }
    }
}
