package fr.bindzem.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(entities = [Feed::class, Item::class], version = 1, exportSchema = false)
abstract class BzDatabase : RoomDatabase() {
    abstract fun dao(): BzDao

    companion object {
        @Volatile private var instance: BzDatabase? = null

        fun get(context: Context): BzDatabase = instance ?: synchronized(this) {
            instance ?: Room.databaseBuilder(context.applicationContext, BzDatabase::class.java, "bindzem.db")
                .build().also { instance = it }
        }
    }
}
