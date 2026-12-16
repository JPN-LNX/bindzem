package fr.bindzem.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(entities = [Feed::class, Item::class], version = 2, exportSchema = false)
abstract class BzDatabase : RoomDatabase() {
    abstract fun dao(): BzDao

    companion object {
        /** 0.5 : option « article complet » par flux. */
        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE feeds ADD COLUMN fullText INTEGER NOT NULL DEFAULT 0")
            }
        }

        @Volatile private var instance: BzDatabase? = null

        fun get(context: Context): BzDatabase = instance ?: synchronized(this) {
            instance ?: Room.databaseBuilder(context.applicationContext, BzDatabase::class.java, "bindzem.db")
                .addMigrations(MIGRATION_1_2)
                .build().also { instance = it }
        }
    }
}
