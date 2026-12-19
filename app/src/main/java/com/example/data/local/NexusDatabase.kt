package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        ApkEntity::class,
        SessionEntity::class,
        StepResultEntity::class,
        DiagnosticEntity::class,
        ReportEntity::class,
        AuditEntity::class
    ],
    version = 1,
    exportSchema = false
)
abstract class NexusDatabase : RoomDatabase() {
    abstract fun nexusDao(): NexusDao

    companion object {
        @Volatile
        private var instance: NexusDatabase? = null

        fun getInstance(context: Context): NexusDatabase {
            return instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    NexusDatabase::class.java,
                    "nexus_devicelab.db"
                ).build().also { instance = it }
            }
        }
    }
}
