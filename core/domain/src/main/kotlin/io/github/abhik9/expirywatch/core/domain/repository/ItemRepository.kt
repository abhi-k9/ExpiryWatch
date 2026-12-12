package io.github.abhik9.expirywatch.core.domain.repository

import io.github.abhik9.expirywatch.core.model.Item
import io.github.abhik9.expirywatch.core.model.ItemStatus
import java.time.LocalDate
import kotlinx.coroutines.flow.Flow

interface ItemRepository {
    /** Items still in stock, in no particular order. */
    fun observeActiveItems(): Flow<List<Item>>

    /** Items used up or thrown away on or after [since]. */
    fun observeFinishedItems(since: LocalDate): Flow<List<Item>>

    /** All finished items, most recent finish date first, including older records with an unknown date. */
    fun observeHistory(): Flow<List<Item>>

    fun observeItem(id: Long): Flow<Item?>

    suspend fun getActiveItems(): List<Item>

    /** Inserts a new item (when [Item.id] is 0) or updates an existing one. Returns its id. */
    suspend fun upsert(item: Item): Long

    /** Saves all of [items] like [upsert], or none of them if one fails. Returns their ids in order. */
    suspend fun upsertAll(items: List<Item>): List<Long>

    /**
     * Replaces [original] and adds the extra packages in one transaction. Returns false without
     * writing anything if the item changed or disappeared while the editor was open.
     */
    suspend fun updateIfUnchanged(original: Item, updated: Item, additional: List<Item>): Boolean

    /** Moves between stock and history. Returns false if the item is missing or already on that side. */
    suspend fun updateStatus(id: Long, status: ItemStatus, finishedDate: LocalDate?): Boolean

    /**
     * Leaves the items out of reminders until [until] (see [Item.remindersSnoozedUntil]), or
     * includes them again when it's `null`.
     */
    suspend fun snoozeReminders(ids: Collection<Long>, until: LocalDate?)

    /** Puts the items in the group with [groupId], or takes them out of any group when it's `null`. */
    suspend fun moveToGroup(ids: Collection<Long>, groupId: Long?)

    suspend fun delete(id: Long)

    /** Puts a deleted [item] back, with its id. */
    suspend fun restore(item: Item)
}
