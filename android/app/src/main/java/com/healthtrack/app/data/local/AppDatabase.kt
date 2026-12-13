package com.healthtrack.app.data.local

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [GlucoseEntity::class, BloodPressureEntity::class, ActivityEntity::class, Hba1cEntity::class],
    version = 2,
    exportSchema = true,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun glucoseDao(): GlucoseDao
    abstract fun bloodPressureDao(): BloodPressureDao
    abstract fun activityDao(): ActivityDao
    abstract fun hba1cDao(): Hba1cDao
    abstract fun recordsDao(): RecordsDao

    companion object {
        /** Version 2 adds HbA1c. Existing readings are kept. */
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """CREATE TABLE IF NOT EXISTS `hba1c_readings` (
                        `id` TEXT NOT NULL, `userId` TEXT NOT NULL, `measuredAt` INTEGER NOT NULL,
                        `percent` REAL NOT NULL, `note` TEXT, `updatedAt` INTEGER NOT NULL,
                        `deleted` INTEGER NOT NULL, `pendingSync` INTEGER NOT NULL, PRIMARY KEY(`id`))"""
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_hba1c_readings_userId_measuredAt` ON `hba1c_readings` (`userId`, `measuredAt`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_hba1c_readings_userId_pendingSync` ON `hba1c_readings` (`userId`, `pendingSync`)")
            }
        }
    }
}
