package com.example.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.example.model.CashEntry
import com.example.model.FixedExpense
import com.example.model.SaleRecord
import com.example.model.SellerProfile
import com.example.model.StockItem
import com.example.model.StockMovement

@Database(
    entities = [CashEntry::class, StockItem::class, SaleRecord::class, SellerProfile::class, FixedExpense::class, StockMovement::class],
    version = 3,
    exportSchema = true
)
abstract class PrumoDatabase : RoomDatabase() {
    abstract fun prumoDao(): PrumoDao

    companion object {
        internal val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE cash_entries ADD COLUMN saleId INTEGER")
                db.execSQL("ALTER TABLE stock_items ADD COLUMN initialQuantity INTEGER NOT NULL DEFAULT 0")
                db.execSQL("UPDATE stock_items SET initialQuantity = quantity")
                db.execSQL("ALTER TABLE sale_records ADD COLUMN stockItemId INTEGER")
                db.execSQL("ALTER TABLE sale_records ADD COLUMN paymentMethod TEXT NOT NULL DEFAULT 'Pix'")
                db.execSQL("ALTER TABLE sale_records ADD COLUMN account TEXT NOT NULL DEFAULT 'Conta Principal'")
                db.execSQL("ALTER TABLE sale_records ADD COLUMN paymentStatus TEXT NOT NULL DEFAULT 'PAID'")
                db.execSQL("""
                    CREATE TABLE IF NOT EXISTS stock_movements (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        stockItemId INTEGER NOT NULL,
                        sku TEXT NOT NULL,
                        productName TEXT NOT NULL,
                        movementType TEXT NOT NULL,
                        quantity INTEGER NOT NULL,
                        unitCostCents INTEGER NOT NULL,
                        referenceNote TEXT NOT NULL,
                        dateMillis INTEGER NOT NULL
                    )
                """.trimIndent())
            }
        }

        internal val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                val duplicates = mutableListOf<String>()
                db.query(
                    """
                    SELECT sku, COUNT(*) AS occurrences
                    FROM stock_items
                    GROUP BY sku COLLATE NOCASE
                    HAVING COUNT(*) > 1
                    ORDER BY sku COLLATE NOCASE
                    """.trimIndent()
                ).use { cursor ->
                    while (cursor.moveToNext()) {
                        duplicates += "${cursor.getString(0)} (${cursor.getInt(1)} registros)"
                    }
                }
                check(duplicates.isEmpty()) {
                    "Migração 2→3 cancelada: existem SKUs duplicados sem diferenciar maiúsculas/minúsculas: ${duplicates.take(20).joinToString()}. Nenhum registro foi removido ou alterado. Corrija os SKUs duplicados e tente novamente."
                }

                db.execSQL(
                    """
                    CREATE TABLE stock_items_new (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        sku TEXT COLLATE NOCASE NOT NULL,
                        name TEXT NOT NULL,
                        category TEXT NOT NULL,
                        unit TEXT NOT NULL,
                        quantity INTEGER NOT NULL,
                        minStock INTEGER NOT NULL,
                        leadTimeDays INTEGER NOT NULL,
                        avgDailySales REAL NOT NULL,
                        unitCostCents INTEGER NOT NULL,
                        unitPriceCents INTEGER NOT NULL,
                        soldUnitsCount INTEGER NOT NULL,
                        lossUnitsCount INTEGER NOT NULL,
                        initialQuantity INTEGER NOT NULL DEFAULT 0
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    INSERT INTO stock_items_new (
                        id, sku, name, category, unit, quantity, minStock, leadTimeDays,
                        avgDailySales, unitCostCents, unitPriceCents, soldUnitsCount,
                        lossUnitsCount, initialQuantity
                    )
                    SELECT
                        id, sku, name, category, unit, quantity, minStock, leadTimeDays,
                        avgDailySales, unitCostCents, unitPriceCents, soldUnitsCount,
                        lossUnitsCount, initialQuantity
                    FROM stock_items
                    """.trimIndent()
                )
                db.execSQL("DROP TABLE stock_items")
                db.execSQL("ALTER TABLE stock_items_new RENAME TO stock_items")
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS index_stock_items_sku ON stock_items(sku)"
                )
            }
        }

        @Volatile private var INSTANCE: PrumoDatabase? = null

        fun getInstance(context: Context): PrumoDatabase = INSTANCE ?: synchronized(this) {
            INSTANCE ?: Room.databaseBuilder(
                context.applicationContext, PrumoDatabase::class.java, "prumo_gestao.db"
            ).addMigrations(MIGRATION_1_2, MIGRATION_2_3).build().also { INSTANCE = it }
        }
    }
}
