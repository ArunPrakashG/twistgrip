package com.arunprakashg.pitwall.data.garage

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow
import java.time.LocalDate

enum class ExpenseKind(val key: String, val label: String) {
    Service("service", "Service"), Tyres("tyres", "Tyres"), Insurance("insurance", "Insurance"),
    Repairs("repairs", "Repairs"), Parts("parts", "Parts"), Other("other", "Other"),
}

/** Something other than fuel that the rider paid for. Kept on this phone, and in the rider's own export. */
@Entity(tableName = "expense", indices = [Index("bikeId")])
data class Expense(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    /** An [ExpenseKind.key]. */
    val kind: String,
    val amountRs: Double,
    /** The day it was paid, in days since 1970: a day has no time zone. */
    val paidDay: Long,
    val note: String? = null,
    /** Insurance only: the first day it covers, and for how many months. */
    val startDay: Long? = null,
    val months: Int? = null,
    /** Which of the rider's bikes it was for. */
    val bikeId: Long? = null,
) {
    val what: ExpenseKind get() = ExpenseKind.entries.firstOrNull { it.key == kind } ?: ExpenseKind.Other
    val paidOn: LocalDate get() = LocalDate.ofEpochDay(paidDay)
}

@Dao
interface ExpenseDao {
    @Query("SELECT * FROM expense ORDER BY paidDay DESC, id DESC")
    fun all(): Flow<List<Expense>>

    @Insert suspend fun insert(e: Expense): Long

    @Update suspend fun update(e: Expense)

    @Query("DELETE FROM expense WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("UPDATE expense SET bikeId = :id WHERE bikeId IS NULL")
    suspend fun claim(id: Long)
}
