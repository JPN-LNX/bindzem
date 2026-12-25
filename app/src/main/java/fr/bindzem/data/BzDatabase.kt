package fr.bindzem.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(entities = [Feed::class, Item::class, Listening::class], version = 3, exportSchema = false)
abstract class BzDatabase : RoomDatabase() {
    abstract fun dao(): BzDao

    companion object {
        /** 0.5 : option « article complet » par flux. */
        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE feeds ADD COLUMN fullText INTEGER NOT NULL DEFAULT 0")
            }
        }

        /** 0.11 : dossiers d'abonnements et temps d'écoute. */
        private val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE feeds ADD COLUMN folder TEXT")
                db.execSQL("CREATE TABLE IF NOT EXISTS `listening` (`day` INTEGER NOT NULL, `feedId` INTEGER NOT NULL, `title` TEXT NOT NULL, `ms` INTEGER NOT NULL, PRIMARY KEY(`day`, `feedId`))")
            }
        }

        @Volatile private var instance: BzDatabase? = null

        fun get(context: Context): BzDatabase = instance ?: synchronized(this) {
            instance ?: Room.databaseBuilder(context.applicationContext, BzDatabase::class.java, "bindzem.db")
                .addMigrations(MIGRATION_1_2, MIGRATION_2_3)
                .build().also { instance = it }
        }
    }
}
