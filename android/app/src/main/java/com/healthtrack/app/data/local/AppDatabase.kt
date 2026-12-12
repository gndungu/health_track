package com.healthtrack.app.data.local

import androidx.room.Database
import androidx.room.RoomDatabase

@Database(
    entities = [GlucoseEntity::class, BloodPressureEntity::class, ActivityEntity::class],
    version = 1,
    exportSchema = true,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun glucoseDao(): GlucoseDao
    abstract fun bloodPressureDao(): BloodPressureDao
    abstract fun activityDao(): ActivityDao
}
