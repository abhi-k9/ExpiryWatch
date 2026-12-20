package io.github.abhik9.expirywatch.core.data.repository

import androidx.room.withTransaction
import io.github.abhik9.expirywatch.core.common.diagnostics.EventLog
import io.github.abhik9.expirywatch.core.database.ExpiryWatchDatabase
import io.github.abhik9.expirywatch.core.database.model.PopulatedItem
import io.github.abhik9.expirywatch.core.database.model.asEntity
import io.github.abhik9.expirywatch.core.database.model.asExternalModel
import io.github.abhik9.expirywatch.core.domain.repository.ItemRepository
import io.github.abhik9.expirywatch.core.model.Item
import io.github.abhik9.expirywatch.core.model.ItemStatus
import io.github.abhik9.expirywatch.core.model.ProductInfo
import java.time.LocalDate
import javax.inject.Inject
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/** Records changes by id only: item names and notes are personal data. */
internal class RoomItemRepository @Inject constructor(
    private val database: ExpiryWatchDatabase,
    private val log: EventLog,
) : ItemRepository {
    private val itemDao = database.itemDao()

    override fun observeActiveItems(): Flow<List<Item>> =
        itemDao.observeActive().map { it.map(PopulatedItem::asExternalModel) }

    override fun observeFinishedItems(since: LocalDate): Flow<List<Item>> =
        itemDao.observeFinished(since).map { it.map(PopulatedItem::asExternalModel) }

    override fun observeHistory(): Flow<List<Item>> =
        itemDao.observeHistory().map { it.map(PopulatedItem::asExternalModel) }

    override fun observeItem(id: Long): Flow<Item?> = itemDao.observe(id).map { it?.asExternalModel() }

    override suspend fun getActiveItems(): List<Item> = itemDao.getActive().map(PopulatedItem::asExternalModel)

    override suspend fun upsert(item: Item): Long = if (item.id == 0L) {
        itemDao.insert(item.asEntity()).also { id -> log.record { "items: added #$id, expires ${item.expiryDate}" } }
    } else {
        itemDao.update(item.asEntity())
        log.record { "items: updated #${item.id}, expires ${item.expiryDate}" }
        item.id
    }

    override suspend fun save(
        original: Item?,
        item: Item,
        additional: List<Item>,
        product: ProductInfo?,
    ): Long? = reportingFailures {
        database.withTransaction {
            // Status, snooze and group updates do not bump updatedAt. Compare the complete row
            // under the same write lock used for packages and the scanner's product history.
            if (original != null && itemDao.getById(original.id) != original.asEntity()) return@withTransaction null
            val id = upsert(item)
            additional.forEach { upsert(it) }
            if (product != null) database.productDao().upsert(product.asEntity())
            id
        }
    }

    override suspend fun updateStatus(id: Long, status: ItemStatus, finishedDate: LocalDate?): Boolean {
        val changed = itemDao.updateStatus(id, status, finishedDate) != 0
        if (changed) log.record { "items: #$id is now $status" }
        return changed
    }

    override suspend fun moveToGroup(ids: Collection<Long>, groupId: Long?) {
        if (ids.isEmpty()) return
        itemDao.setGroup(ids.toList(), groupId)
        log.record { "items: ${ids.joinToString { "#$it" }} moved to ${groupId?.let { "group #$it" } ?: "no group"}" }
    }

    override suspend fun snoozeReminders(ids: Collection<Long>, until: LocalDate?) {
        if (ids.isEmpty()) return
        itemDao.setRemindersSnoozedUntil(ids.toList(), until)
        val change = when (until) {
            null -> "resumed"
            Item.SNOOZED_INDEFINITELY -> "snoozed indefinitely"
            else -> "snoozed until $until"
        }
        log.record { "items: reminders for ${ids.joinToString { "#$it" }} $change" }
    }

    override suspend fun delete(id: Long) {
        itemDao.delete(id)
        log.record { "items: deleted #$id" }
    }

    override suspend fun restore(item: Item) {
        itemDao.insert(item.asEntity())
        log.record { "items: restored #${item.id}" }
    }
}
