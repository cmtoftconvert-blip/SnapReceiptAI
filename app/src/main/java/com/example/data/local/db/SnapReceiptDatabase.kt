package com.example.data.local.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.example.domain.model.DefaultCategories
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

@Database(
    entities = [
        ReceiptEntity::class,
        ExpenseEntity::class,
        CategoryEntity::class,
        BudgetEntity::class,
        AiInsightEntity::class
    ],
    version = 2,
    exportSchema = false
)
abstract class SnapReceiptDatabase : RoomDatabase() {
    abstract fun receiptDao(): ReceiptDao
    abstract fun expenseDao(): ExpenseDao
    abstract fun categoryDao(): CategoryDao
    abstract fun budgetDao(): BudgetDao
    abstract fun aiInsightDao(): AiInsightDao

    companion object {
        const val DATABASE_NAME = "snapreceipt_ai.db"

        /**
         * Tested migration preserving existing receipt records when upgrading schema from v1 to v2.
         */
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE receipts ADD COLUMN usedAiExtraction INTEGER NOT NULL DEFAULT 0"
                )
            }
        }

        fun build(context: Context): SnapReceiptDatabase {
            lateinit var instance: SnapReceiptDatabase
            instance = Room.databaseBuilder(
                context.applicationContext,
                SnapReceiptDatabase::class.java,
                DATABASE_NAME
            )
                .addMigrations(MIGRATION_1_2)
                .addCallback(object : Callback() {
                    override fun onCreate(db: SupportSQLiteDatabase) {
                        super.onCreate(db)
                        CoroutineScope(Dispatchers.IO).launch {
                            seedDefaultCategories(instance.categoryDao())
                        }
                    }

                    override fun onOpen(db: SupportSQLiteDatabase) {
                        super.onOpen(db)
                        CoroutineScope(Dispatchers.IO).launch {
                            seedDefaultCategories(instance.categoryDao())
                        }
                    }
                })
                .build()
            return instance
        }

        suspend fun seedDefaultCategories(categoryDao: CategoryDao) {
            val entities = DefaultCategories.all.map {
                CategoryEntity(
                    id = it.id,
                    name = it.name,
                    iconName = it.iconName,
                    colorHex = it.colorHex,
                    isDefault = it.isDefault
                )
            }
            categoryDao.insertAll(entities)
        }
    }
}
