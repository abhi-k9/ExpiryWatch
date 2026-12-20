package io.github.abhik9.expirywatch.core.testing.repository

import io.github.abhik9.expirywatch.core.domain.repository.ItemRepository
import io.github.abhik9.expirywatch.core.model.CustomGroup
import io.github.abhik9.expirywatch.core.model.Item
import io.github.abhik9.expirywatch.core.model.ItemStatus
import io.github.abhik9.expirywatch.core.model.ProductInfo
import java.time.LocalDate
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update

/** Items in memory. Moving items to a group looks the group up in [groups], when there are any. */
class FakeItemRepository(
    initialItems: List<Item> = emptyList(),
    private val groups: FakeCustomGroupRepository? = null,
) : ItemRepository {
    private val items = MutableStateFlow(initialItems.associateBy { it.id })
    private var nextId = (initialItems.maxOfOrNull { it.id } ?: 0) + 1

    val currentItems: List<Item> get() = items.value.values.toList()

    fun setItems(newItems: List<Item>) {
        items.value = newItems.associateBy { it.id }
        nextId = (newItems.maxOfOrNull { it.id } ?: 0) + 1
    }

    override fun observeActiveItems(): Flow<List<Item>> =
        items.map { all -> all.values.filter { it.status == ItemStatus.ACTIVE } }

    override fun observeFinishedItems(since: LocalDate): Flow<List<Item>> = items.map { all ->
        all.values.filter { item ->
            item.status != ItemStatus.ACTIVE && item.finishedDate?.let { it >= since } == true
        }
    }

    override fun observeHistory(): Flow<List<Item>> = items.map { all ->
        all.values.filter { it.status != ItemStatus.ACTIVE }
            .sortedWith(compareByDescending<Item> { it.finishedDate }.thenByDescending { it.id })
    }

    override fun observeItem(id: Long): Flow<Item?> = items.map { it[id] }

    override suspend fun getActiveItems(): List<Item> = currentItems.filter { it.status == ItemStatus.ACTIVE }

    override suspend fun upsert(item: Item): Long {
        val id = if (item.id == 0L) nextId++ else item.id
        items.update { it + (id to item.copy(id = id)) }
        return id
    }

    val history = FakeProductHistoryRepository()
    var saveFailure: java.io.IOException? = null

    override suspend fun save(
        original: Item?,
        item: Item,
        additional: List<Item>,
        product: ProductInfo?,
    ): Long? {
        saveFailure?.let { throw it }
        // Publish the whole batch in one emission, just as a Room transaction would.
        val snapshot = items.value
        if (original != null && snapshot[original.id] != original) return null
        val id = if (original == null) nextId++ else item.id
        val changes = listOf(item.copy(id = id)) + additional.map { it.copy(id = nextId++) }
        if (!items.compareAndSet(snapshot, snapshot + changes.associateBy { it.id })) return null
        if (product != null) history.remember(product)
        return id
    }

    override suspend fun updateStatus(id: Long, status: ItemStatus, finishedDate: LocalDate?): Boolean {
        // Match the DAO's conditional update. Two callers can finish the same row concurrently,
        // but only the first transition from active to finished reports a change.
        while (true) {
            val all = items.value
            val item = all[id] ?: return false
            if ((item.status == ItemStatus.ACTIVE) == (status == ItemStatus.ACTIVE)) return false
            val updated = all + (id to item.copy(status = status, finishedDate = finishedDate))
            if (items.compareAndSet(all, updated)) return true
        }
    }

    override suspend fun moveToGroup(ids: Collection<Long>, groupId: Long?) {
        val group = groupId?.let { id -> groups?.currentGroups?.find { it.id == id } ?: CustomGroup(id, "", "") }
        items.update { all -> all.mapValues { (id, item) -> if (id in ids) item.copy(customGroup = group) else item } }
    }

    override suspend fun snoozeReminders(ids: Collection<Long>, until: LocalDate?) = items.update { all ->
        all.mapValues { (id, item) -> if (id in ids) item.copy(remindersSnoozedUntil = until) else item }
    }

    override suspend fun delete(id: Long) {
        items.update { it - id }
    }

    override suspend fun restore(item: Item) {
        items.update { it + (item.id to item) }
    }
}
