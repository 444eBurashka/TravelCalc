package com.example.travelcalc

import android.content.Context
import androidx.room.*
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import java.time.LocalDate
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "trips")
internal data class TripRow(
    @PrimaryKey val id: String,
    val position: Int,
    val name: String,
    val currency: String,
    val archived: Boolean,
    val people: String,
    val rates: String,
    val budget: String,
    @ColumnInfo(defaultValue = "'[]'") val stops: String = "[]",
)

@Entity(
    tableName = "expenses",
    primaryKeys = ["tripId", "id"],
    foreignKeys = [ForeignKey(entity = TripRow::class, parentColumns = ["id"],
        childColumns = ["tripId"], onDelete = ForeignKey.CASCADE)],
)
internal data class ExpenseRow(
    val tripId: String,
    val id: String,
    val position: Int,
    val epochDay: Long,
    val title: String,
    val amount: String,
    val currency: String,
    val payer: String,
    val details: String,
)

@Entity(tableName = "settings")
internal data class SettingsRow(
    @PrimaryKey val id: Int = 1,
    val palette: String,
    val mode: String,
    val landscape: Boolean,
)

internal data class TripWithExpenses(
    @Embedded val trip: TripRow,
    @Relation(parentColumn = "id", entityColumn = "tripId") val expenses: List<ExpenseRow>,
)

@Dao
internal interface TravelDao {
    @Transaction
    @Query("SELECT * FROM trips ORDER BY position")
    fun observe(): Flow<List<TripWithExpenses>>

    @Transaction
    @Query("SELECT * FROM trips ORDER BY position")
    suspend fun all(): List<TripWithExpenses>

    @Transaction
    @Query("SELECT * FROM trips WHERE id = :id")
    suspend fun get(id: String): TripWithExpenses?

    @Query("SELECT * FROM settings WHERE id = 1")
    suspend fun settings(): SettingsRow?

    @Upsert suspend fun saveSettings(row: SettingsRow)
    @Upsert suspend fun saveTrip(row: TripRow)
    @Upsert suspend fun saveTrips(rows: List<TripRow>)
    @Upsert suspend fun saveExpenses(rows: List<ExpenseRow>)
    @Upsert suspend fun saveExpense(row: ExpenseRow)

    @Query("SELECT * FROM expenses WHERE tripId = :tripId AND id = :id")
    suspend fun expense(tripId: String, id: String): ExpenseRow?

    @Query("DELETE FROM trips WHERE id = :id")
    suspend fun delete(id: String)

    @Query("DELETE FROM expenses WHERE tripId = :tripId AND id = :id")
    suspend fun deleteExpense(tripId: String, id: String)

    @Query("SELECT COALESCE(MAX(position), -1) + 1 FROM trips")
    suspend fun nextPosition(): Int
}

@Database(entities = [TripRow::class, ExpenseRow::class, SettingsRow::class], version = 3, exportSchema = true)
internal abstract class TravelDatabase : RoomDatabase() {
    abstract fun dao(): TravelDao

    companion object {
        fun open(context: Context, name: String = "travelcalc.db"): TravelDatabase =
            Room.databaseBuilder(context.applicationContext, TravelDatabase::class.java, name)
                .addMigrations(MIGRATION_1_2, MIGRATION_2_3)
                .build()

        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE trips ADD COLUMN stops TEXT NOT NULL DEFAULT '[]'")
            }
        }

        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("""
                    CREATE TABLE expenses_new (
                        tripId TEXT NOT NULL, id TEXT NOT NULL, position INTEGER NOT NULL,
                        epochDay INTEGER NOT NULL, title TEXT NOT NULL, amount TEXT NOT NULL,
                        currency TEXT NOT NULL, payer TEXT NOT NULL, details TEXT NOT NULL,
                        PRIMARY KEY(tripId, id),
                        FOREIGN KEY(tripId) REFERENCES trips(id) ON DELETE CASCADE
                    )
                """.trimIndent())
                // LocalDate исключает смещение дня при смене часового пояса.
                db.query("SELECT tripId, id, date FROM expenses").use { rows ->
                    while (rows.moveToNext()) {
                        val day = LocalDate.parse(rows.getString(2)).toEpochDay()
                        db.execSQL("""
                            INSERT INTO expenses_new
                            SELECT tripId, id, position, ?, title, amount, currency, payer, details
                            FROM expenses WHERE tripId = ? AND id = ?
                        """.trimIndent(), arrayOf<Any>(day, rows.getString(0), rows.getString(1)))
                    }
                }
                db.execSQL("DROP TABLE expenses")
                db.execSQL("ALTER TABLE expenses_new RENAME TO expenses")
            }
        }
    }
}
