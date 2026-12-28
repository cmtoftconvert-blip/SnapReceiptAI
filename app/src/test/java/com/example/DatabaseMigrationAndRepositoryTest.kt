package com.example

import android.content.Context
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.example.core.common.DateFormatter
import com.example.data.local.db.ReceiptEntity
import com.example.data.local.db.SnapReceiptDatabase
import com.example.domain.model.ExtractionStatus
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class DatabaseMigrationAndRepositoryTest {

    private lateinit var context: Context
    private lateinit var db: SnapReceiptDatabase

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, SnapReceiptDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun `seeds all 12 default categories cleanly`() = runBlocking {
        SnapReceiptDatabase.seedDefaultCategories(db.categoryDao())
        val categories = db.categoryDao().observeCategories().first()
        assertEquals(12, categories.size)
        assertTrue(categories.any { it.id == "groceries" && it.name == "Groceries" })
        assertTrue(categories.any { it.id == "other" && it.name == "Other" })
    }

    @Test
    fun `inserts confirmed receipt, detects duplicate hash or merchant-date-total, and deletes cleanly`() = runBlocking {
        val day = DateFormatter.calendarToEpochDay(2026, 4, 15)
        val receipt = ReceiptEntity(
            id = "rec_1",
            merchantName = "Whole Foods",
            purchaseDateEpochDay = day,
            subtotalCents = 4000L,
            taxCents = 320L,
            tipCents = null,
            totalCents = 4320L,
            currencyCode = "USD",
            imagePathsSerialized = "",
            imageHash = "abc123hash",
            rawOcrText = "WHOLE FOODS",
            extractionStatus = ExtractionStatus.CONFIRMED.name,
            categoryId = "groceries",
            notes = null,
            uncertainFieldsSerialized = "",
            extractionError = null,
            usedAiExtraction = false,
            createdAtMillis = 1000L,
            updatedAtMillis = 1000L
        )
        db.receiptDao().upsertReceipt(receipt)

        val confirmed = db.receiptDao().getConfirmedReceiptsOnce()
        assertEquals(1, confirmed.size)
        assertEquals(4320L, confirmed.first().totalCents)

        val duplicates = db.receiptDao().findPotentialDuplicates(
            imageHash = "abc123hash",
            merchant = "Whole Foods",
            dateEpochDay = day,
            totalCents = 4320L
        )
        assertEquals(1, duplicates.size)

        db.receiptDao().deleteReceiptById("rec_1")
        assertTrue(db.receiptDao().getConfirmedReceiptsOnce().isEmpty())
    }

    @Test
    fun `migration 1 to 2 adds usedAiExtraction column while preserving rows`() {
        val dbName = "migration_test_${System.currentTimeMillis()}.db"
        val callback = object : SupportSQLiteOpenHelper.Callback(1) {
            override fun onCreate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS receipts (
                        id TEXT NOT NULL PRIMARY KEY,
                        merchantName TEXT,
                        purchaseDateEpochDay INTEGER,
                        subtotalCents INTEGER,
                        taxCents INTEGER,
                        tipCents INTEGER,
                        totalCents INTEGER,
                        currencyCode TEXT NOT NULL,
                        imagePathsSerialized TEXT NOT NULL,
                        imageHash TEXT,
                        rawOcrText TEXT,
                        extractionStatus TEXT NOT NULL,
                        categoryId TEXT NOT NULL,
                        notes TEXT,
                        uncertainFieldsSerialized TEXT NOT NULL,
                        extractionError TEXT,
                        createdAtMillis INTEGER NOT NULL,
                        updatedAtMillis INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    INSERT INTO receipts VALUES (
                        'r_legacy', 'Costco', 20500, 10000, 800, NULL, 10800, 'USD',
                        '', NULL, 'COSTCO', 'CONFIRMED', 'groceries', NULL, '', NULL, 100, 100
                    )
                    """.trimIndent()
                )
            }

            override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) {}
        }

        val helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(dbName)
                .callback(callback)
                .build()
        )
        val rawDb = helper.writableDatabase
        SnapReceiptDatabase.MIGRATION_1_2.migrate(rawDb)

        val cursor = rawDb.query("SELECT id, merchantName, usedAiExtraction FROM receipts WHERE id = 'r_legacy'")
        assertTrue(cursor.moveToFirst())
        assertEquals("Costco", cursor.getString(1))
        assertEquals(0, cursor.getInt(2))
        cursor.close()
        rawDb.close()
        context.deleteDatabase(dbName)
    }
}
