package com.genericdoc.app.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [DocumentEntity::class, PageEntity::class],
    version = 3,
    exportSchema = true
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun documentDao(): DocumentDao

    companion object {
        @Volatile
        private var instance: AppDatabase? = null

        private fun sqlNormalizeExpr(col: String): String =
            "LOWER(" +
                "REPLACE(REPLACE(REPLACE(REPLACE(REPLACE(REPLACE(REPLACE(" +
                "REPLACE(REPLACE(REPLACE(REPLACE(REPLACE(REPLACE(REPLACE(" +
                "$col, 'á','a'), 'é','e'), 'í','i'), 'ó','o'), 'ú','u'), 'ü','u'), 'ñ','n')," +
                "'Á','a'), 'É','e'), 'Í','i'), 'Ó','o'), 'Ú','u'), 'Ü','u'), 'Ñ','n')" +
                ")"

        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE documents ADD COLUMN normalizedTitle TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE documents ADD COLUMN normalizedOcrText TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE pages ADD COLUMN normalizedOcrText TEXT NOT NULL DEFAULT ''")

                db.execSQL(
                    "UPDATE documents SET normalizedTitle = ${sqlNormalizeExpr("title")}, " +
                        "normalizedOcrText = ${sqlNormalizeExpr("ocrFullText")}"
                )
                db.execSQL(
                    "UPDATE pages SET normalizedOcrText = ${sqlNormalizeExpr("ocrText")}"
                )
            }
        }

        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE documents ADD COLUMN sourceFilePath TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE documents ADD COLUMN pageCount INTEGER NOT NULL DEFAULT 0")
                db.execSQL(
                    "UPDATE documents SET pageCount = (SELECT COUNT(*) FROM pages WHERE documentId = documents.id)"
                )
            }
        }

        fun getInstance(context: Context): AppDatabase {
            return instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "genericdoc_library.db"
                )
                    .addMigrations(MIGRATION_1_2, MIGRATION_2_3)
                    .build()
                    .also { instance = it }
            }
        }
    }
}
