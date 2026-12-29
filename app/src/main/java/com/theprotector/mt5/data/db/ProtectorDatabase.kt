package com.theprotector.mt5.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        RulesEntity::class,
        SessionStateEntity::class,
        EventLogEntity::class
    ],
    version = 1,
    exportSchema = false
)
abstract class ProtectorDatabase : RoomDatabase() {
    abstract fun protectorDao(): ProtectorDao

    companion object {
        @Volatile
        private var INSTANCE: ProtectorDatabase? = null

        fun getInstance(context: Context): ProtectorDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    ProtectorDatabase::class.java,
                    "the_protector.db"
                ).fallbackToDestructiveMigration()
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
