package com.quilterrier.app.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.quilterrier.app.R

@Database(
    entities = [
        Pet::class,
        PetTask::class,
        Category::class,
        DirectoryCategory::class,
        DirectoryEntry::class,
        ProductCategory::class,
        Product::class,
        ProductStoreLink::class,
        EventGroup::class,
        PetEvent::class,
        PetWeight::class
    ],
    version = 21,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun petDao(): PetDao

    companion object {
        @Volatile
        private var INSTANCE: AppDatabase? = null

                val MIGRATION_18_19 = object : Migration(18, 19) {
                        override fun migrate(db: SupportSQLiteDatabase) {
                                db.execSQL("ALTER TABLE pet_tasks ADD COLUMN personDirectoryEntryId INTEGER")
                                db.execSQL("ALTER TABLE pet_tasks ADD COLUMN placeDirectoryEntryId INTEGER")
                                db.execSQL(
                                        """
                                        UPDATE pet_tasks
                                        SET personDirectoryEntryId = directoryEntryId
                                        WHERE directoryEntryId IS NOT NULL
                                            AND EXISTS (
                                                    SELECT 1
                                                    FROM directory_entries
                                                    WHERE directory_entries.id = pet_tasks.directoryEntryId
                                                        AND directory_entries.type = 'PERSON'
                                            )
                                        """.trimIndent()
                                )
                                db.execSQL(
                                        """
                                        UPDATE pet_tasks
                                        SET placeDirectoryEntryId = directoryEntryId
                                        WHERE directoryEntryId IS NOT NULL
                                            AND EXISTS (
                                                    SELECT 1
                                                    FROM directory_entries
                                                    WHERE directory_entries.id = pet_tasks.directoryEntryId
                                                        AND directory_entries.type = 'PLACE'
                                            )
                                        """.trimIndent()
                                )
                                db.execSQL("CREATE INDEX IF NOT EXISTS index_pet_tasks_personDirectoryEntryId ON pet_tasks(personDirectoryEntryId)")
                                db.execSQL("CREATE INDEX IF NOT EXISTS index_pet_tasks_placeDirectoryEntryId ON pet_tasks(placeDirectoryEntryId)")

                                db.execSQL("ALTER TABLE pet_events ADD COLUMN personDirectoryEntryId INTEGER")
                                db.execSQL("ALTER TABLE pet_events ADD COLUMN placeDirectoryEntryId INTEGER")
                                db.execSQL(
                                        """
                                        UPDATE pet_events
                                        SET personDirectoryEntryId = directoryEntryId
                                        WHERE directoryEntryId IS NOT NULL
                                            AND EXISTS (
                                                    SELECT 1
                                                    FROM directory_entries
                                                    WHERE directory_entries.id = pet_events.directoryEntryId
                                                        AND directory_entries.type = 'PERSON'
                                            )
                                        """.trimIndent()
                                )
                                db.execSQL(
                                        """
                                        UPDATE pet_events
                                        SET placeDirectoryEntryId = directoryEntryId
                                        WHERE directoryEntryId IS NOT NULL
                                            AND EXISTS (
                                                    SELECT 1
                                                    FROM directory_entries
                                                    WHERE directory_entries.id = pet_events.directoryEntryId
                                                        AND directory_entries.type = 'PLACE'
                                            )
                                        """.trimIndent()
                                )
                                db.execSQL("CREATE INDEX IF NOT EXISTS index_pet_events_personDirectoryEntryId ON pet_events(personDirectoryEntryId)")
                                db.execSQL("CREATE INDEX IF NOT EXISTS index_pet_events_placeDirectoryEntryId ON pet_events(placeDirectoryEntryId)")
                        }
                }

        private fun seedDefaultCategories(db: SupportSQLiteDatabase, context: Context) {
            val categories = listOf(
                arrayOf<Any>("cat_medicamento", context.getString(R.string.cat_name_medication), "MedicalServices", 1, 1),
                arrayOf<Any>("cat_vacuna",      context.getString(R.string.cat_name_vaccine),    "Syringe",         1, 1),
                arrayOf<Any>("cat_bano",        context.getString(R.string.cat_name_bath),        "Bathtub",        0, 1),
                arrayOf<Any>("cat_unas",        context.getString(R.string.cat_name_nails),       "ContentCut",     0, 1),
                arrayOf<Any>("cat_peso",        context.getString(R.string.cat_name_weight),      "Scale",          1, 1),
                arrayOf<Any>("cat_cumpleanos",  context.getString(R.string.cat_name_birthday),    "Celebration",    0, 1)
            )
            categories.forEach { row ->
                db.execSQL(
                    "INSERT OR IGNORE INTO categories (id, name, iconName, isMedicalRecord, isDefault) VALUES (?, ?, ?, ?, ?)",
                    row
                )
            }
        }

        private fun seedDefaultDirectoryCategories(db: SupportSQLiteDatabase, context: Context) {
            val categories = listOf(
                arrayOf<Any>(1L, context.getString(R.string.directory_category_veterinarian), DirectoryType.PERSON.name, 1),
                arrayOf<Any>(2L, context.getString(R.string.directory_category_clinic), DirectoryType.PLACE.name, 1),
                arrayOf<Any>(3L, context.getString(R.string.directory_category_walker), DirectoryType.PERSON.name, 1),
                arrayOf<Any>(4L, context.getString(R.string.directory_category_store), DirectoryType.PLACE.name, 1),
                arrayOf<Any>(5L, context.getString(R.string.directory_category_grooming), DirectoryType.PLACE.name, 1)
            )
            categories.forEach { row ->
                db.execSQL(
                    "INSERT OR IGNORE INTO directory_categories (id, name, type, isDefault) VALUES (?, ?, ?, ?)",
                    row
                )
            }
        }

        private fun seedDefaultProductCategories(db: SupportSQLiteDatabase, context: Context) {
            val categories = listOf(
                arrayOf<Any>(1L, context.getString(R.string.product_category_food), 1),
                arrayOf<Any>(2L, context.getString(R.string.product_category_medication), 1),
                arrayOf<Any>(3L, context.getString(R.string.product_category_hygiene), 1),
                arrayOf<Any>(4L, context.getString(R.string.product_category_accessory), 1)
            )
            categories.forEach { row ->
                db.execSQL(
                    "INSERT OR IGNORE INTO product_categories (id, name, isDefault) VALUES (?, ?, ?)",
                    row
                )
            }
        }

        fun getDatabase(context: Context): AppDatabase {
            return INSTANCE ?: synchronized(this) {
                val instance = Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "quilterrier_database"
                )
                .addMigrations(MIGRATION_18_19)
                .fallbackToDestructiveMigration(dropAllTables = true)
                .addCallback(object : RoomDatabase.Callback() {
                    override fun onCreate(db: SupportSQLiteDatabase) {
                        super.onCreate(db)
                        seedDefaultCategories(db, context.applicationContext)
                        seedDefaultDirectoryCategories(db, context.applicationContext)
                        seedDefaultProductCategories(db, context.applicationContext)
                    }

                    override fun onOpen(db: SupportSQLiteDatabase) {
                        super.onOpen(db)
                        // Always run seed — INSERT OR IGNORE is idempotent.
                        // This ensures new default categories (e.g. cat_cumpleanos) are added
                        // to existing installs without wiping data.
                        seedDefaultCategories(db, context.applicationContext)
                        seedDefaultDirectoryCategories(db, context.applicationContext)
                        seedDefaultProductCategories(db, context.applicationContext)
                    }
                })
                .build()
                INSTANCE = instance
                instance
            }
        }
    }
}

