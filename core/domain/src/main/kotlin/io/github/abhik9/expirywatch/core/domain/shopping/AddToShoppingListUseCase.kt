package io.github.abhik9.expirywatch.core.domain.shopping

import io.github.abhik9.expirywatch.core.domain.productKey
import io.github.abhik9.expirywatch.core.domain.repository.ShoppingRepository
import io.github.abhik9.expirywatch.core.domain.usecase.ItemValidator
import io.github.abhik9.expirywatch.core.model.QuantityUnit
import io.github.abhik9.expirywatch.core.model.ShoppingItem
import java.time.Clock
import java.time.Instant
import javax.inject.Inject
import kotlinx.coroutines.flow.first

sealed interface AddToShoppingListResult {
    val item: ShoppingItem

    /** A new item on the list. */
    data class Added(override val item: ShoppingItem) : AddToShoppingListResult

    /** It was on the list already, and that item now includes what was added. */
    data class AlreadyOnList(override val item: ShoppingItem) : AddToShoppingListResult

    /** It was in the cart, and is back on the list. */
    data class BackOnList(override val item: ShoppingItem) : AddToShoppingListResult
}

/**
 * Adds something to a shopping list without making a duplicate: a product already on the list gets
 * the quantity added to it, and one already in the cart goes back on the list. A product the user
 * knows keeps its name and category, so "milk" goes in as "Milk", under Dairy; see
 * [ObserveKnownProductsUseCase]. Every product added is remembered, to suggest it again.
 */
class AddToShoppingListUseCase @Inject constructor(
    private val shoppingRepository: ShoppingRepository,
    private val observeKnownProducts: ObserveKnownProductsUseCase,
    private val clock: Clock,
) {
    suspend operator fun invoke(listId: Long, entry: ShoppingEntry): AddToShoppingListResult =
        shoppingRepository.withItemTransaction { addEntries(listId, listOf(entry)).single() }

    suspend fun addIfListExists(listId: Long, entry: ShoppingEntry): AddToShoppingListResult? =
        addAllIfListExists(listId, listOf(entry))?.single()

    /**
     * A scan or shared list can outlive its destination. Check under the write lock, then commit
     * every line and its history together. A failed import can safely retry the original text.
     */
    suspend fun addAllIfListExists(listId: Long, entries: List<ShoppingEntry>): List<AddToShoppingListResult>? =
        shoppingRepository.withItemTransaction {
            if (shoppingRepository.getLists().none { it.id == listId }) null else addEntries(listId, entries)
        }

    private suspend fun addEntries(listId: Long, entries: List<ShoppingEntry>): List<AddToShoppingListResult> {
        val existing = mutableMapOf<String, ShoppingItem>()
        for (item in shoppingRepository.getItems(listId)) {
            // Prefer a row that is still on the list over a matching row already in the cart.
            val key = productKey(item.name)
            val previous = existing[key]
            if (previous == null || (previous.isChecked && !item.isChecked)) existing[key] = item
        }
        var knownProducts: Map<String, KnownProduct>? = null
        return entries.map { entry ->
            val key = productKey(entry.name.trim())
            val current = existing[key]
            if (current == null && knownProducts == null) {
                knownProducts = observeKnownProducts().first().associateBy { it.key }
            }
            val added = add(listId, entry, current, knownProducts?.get(key))
            // Repeated lines merge into the row we just persisted, including its generated ID.
            existing[key] = added.item
            added
        }
    }

    private suspend fun add(
        listId: Long,
        entry: ShoppingEntry,
        current: ShoppingItem?,
        known: KnownProduct?,
    ): AddToShoppingListResult {
        val name = entry.name.trim()
        require(name.isNotEmpty()) { "Can't add an item without a name" }
        val now = Instant.now(clock)
        val result = when {
            current == null -> {
                AddToShoppingListResult.Added(
                    ShoppingItem(
                        listId = listId,
                        name = known?.name ?: name,
                        brand = entry.brand,
                        barcode = entry.barcode,
                        category = entry.category ?: known?.category,
                        location = entry.location,
                        quantity = entry.quantity,
                        unit = entry.unit,
                        note = entry.note,
                        createdAt = now,
                    ),
                )
            }

            current.isChecked -> AddToShoppingListResult.BackOnList(
                current.copy(checkedAt = null, quantity = entry.quantity, unit = entry.unit).withDetailsFrom(entry),
            )

            else -> AddToShoppingListResult.AlreadyOnList(current.plus(entry).withDetailsFrom(entry))
        }
        val id = shoppingRepository.upsertItem(result.item)
        shoppingRepository.rememberAdded(result.item.name, result.item.category, now)
        return when (result) {
            is AddToShoppingListResult.Added -> result.copy(item = result.item.copy(id = id))
            else -> result
        }
    }

    /**
     * Adds the quantities when they're in the same unit. When they aren't, a plain "1" gives way to
     * the more precise amount, and otherwise the amount on the list stays.
     */
    private fun ShoppingItem.plus(entry: ShoppingEntry): ShoppingItem = when {
        unit == entry.unit -> copy(quantity = (quantity + entry.quantity).coerceAtMost(ItemValidator.MAX_QUANTITY))
        quantity == 1.0 && unit == QuantityUnit.PIECES -> copy(quantity = entry.quantity, unit = entry.unit)
        else -> this
    }

    /** Fills in details the item doesn't have yet. */
    private fun ShoppingItem.withDetailsFrom(entry: ShoppingEntry) = copy(
        brand = brand ?: entry.brand,
        barcode = barcode ?: entry.barcode,
        category = category ?: entry.category,
        location = location ?: entry.location,
        note = note ?: entry.note,
    )
}
