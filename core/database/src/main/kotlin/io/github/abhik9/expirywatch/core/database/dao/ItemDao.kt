package io.github.abhik9.expirywatch.core.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import io.github.abhik9.expirywatch.core.database.model.ItemEntity
import io.github.abhik9.expirywatch.core.database.model.PopulatedItem
import io.github.abhik9.expirywatch.core.model.ItemStatus
import java.time.LocalDate
import kotlinx.coroutines.flow.Flow

/**
 * Reads inventory with its category, location and group. Room resolves those relations with
 * additional queries, so each read returning [PopulatedItem] uses a transaction for one consistent view.
 * Insights requests dated outcomes inside a reporting window. History also includes older, undated outcomes.
 */
@Dao
interface ItemDao {
    @Transaction
    @Query("SELECT * FROM items WHERE status = 'ACTIVE'")
    fun observeActive(): Flow<List<PopulatedItem>>

    @Transaction
    @Query("SELECT * FROM items WHERE status = 'ACTIVE'")
    suspend fun getActive(): List<PopulatedItem>

    @Transaction
    @Query("SELECT * FROM items WHERE status != 'ACTIVE' AND finished_date >= :since")
    fun observeFinished(since: LocalDate): Flow<List<PopulatedItem>>

    @Transaction
    @Query("SELECT * FROM items WHERE status != 'ACTIVE' ORDER BY finished_date DESC, id DESC")
    fun observeHistory(): Flow<List<PopulatedItem>>

    @Transaction
    @Query("SELECT * FROM items WHERE id = :id")
    fun observe(id: Long): Flow<PopulatedItem?>

    @Transaction
    @Query("SELECT * FROM items")
    suspend fun getAllPopulated(): List<PopulatedItem>

    // Editors compare stored columns only. Renaming a related label need not invalidate a draft.
    @Query("SELECT * FROM items WHERE id = :id")
    suspend fun getById(id: Long): ItemEntity?

    @Query("SELECT * FROM items")
    suspend fun getAll(): List<ItemEntity>

    @Insert
    suspend fun insert(item: ItemEntity): Long

    @Insert
    suspend fun insertAll(items: List<ItemEntity>)

    @Update
    suspend fun update(item: ItemEntity)

    // A late notification or a second tap must not replace an already recorded outcome and date.
    @Query(
        "UPDATE items SET status = :status, finished_date = :finishedDate WHERE id = :id " +
            "AND status != :status AND (status = 'ACTIVE' OR :status = 'ACTIVE')",
    )
    suspend fun updateStatus(id: Long, status: ItemStatus, finishedDate: LocalDate?): Int

    @Query("UPDATE items SET group_id = :groupId WHERE id IN (:ids)")
    suspend fun setGroup(ids: List<Long>, groupId: Long?)

    @Query("UPDATE items SET reminders_snoozed_until = :until WHERE id IN (:ids)")
    suspend fun setRemindersSnoozedUntil(ids: List<Long>, until: LocalDate?)

    @Query("DELETE FROM items WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("DELETE FROM items")
    suspend fun deleteAll()

    @Query("SELECT COUNT(*) FROM items WHERE status = :status")
    suspend fun count(status: ItemStatus): Int
}
