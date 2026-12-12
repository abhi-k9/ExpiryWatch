package io.github.abhik9.expirywatch.core.domain.usecase

import io.github.abhik9.expirywatch.core.domain.productKey
import io.github.abhik9.expirywatch.core.domain.repository.ItemRepository
import io.github.abhik9.expirywatch.core.domain.repository.UserSettingsRepository
import io.github.abhik9.expirywatch.core.model.CustomGroup
import io.github.abhik9.expirywatch.core.model.ExpiryStatus
import io.github.abhik9.expirywatch.core.model.Item
import io.github.abhik9.expirywatch.core.model.ItemSortOrder
import io.github.abhik9.expirywatch.core.model.ProductGrouping
import io.github.abhik9.expirywatch.core.model.daysUntilExpiry
import io.github.abhik9.expirywatch.core.model.expiryStatus
import java.text.Normalizer
import java.time.LocalDate
import java.util.Locale
import javax.inject.Inject
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged

/** Filters applied to the item list. `null` means "any". */
data class ItemQuery(
    val searchText: String = "",
    val status: ExpiryStatus? = null,
    val categoryId: Long? = null,
    val locationId: Long? = null,
    /** One of the user's groups. */
    val groupId: Long? = null,
) {
    val hasFilters: Boolean
        get() = searchText.isNotBlank() || status != null || categoryId != null || locationId != null ||
            groupId != null
}

/** An item together with where it stands on [today][ItemsOverview.today]. */
data class ItemWithExpiry(
    val item: Item,
    val status: ExpiryStatus,
    val daysUntilExpiry: Long,
)

internal fun Item.withExpiry(today: LocalDate, expiringSoonDays: Int): ItemWithExpiry {
    val days = daysUntilExpiry(today)
    return ItemWithExpiry(this, expiryStatus(days, expiringSoonDays), days)
}

/**
 * Active items of the same product, such as three cartons of milk that expire on different days.
 * What counts as the same product is up to the user; see [ProductGrouping]. Items the user put in
 * one of their own groups are grouped by that instead, whatever their product.
 *
 * @property key identifies the group within the list.
 * @property entries soonest to expire first, or for one of the user's groups, in the list's order.
 * @property customGroup the user's group these items are in, if they're grouped by that.
 */
data class ItemGroup(
    val key: String,
    val entries: List<ItemWithExpiry>,
    val customGroup: CustomGroup? = null,
) {
    /** The item to use next: the one that expires first. */
    val next: ItemWithExpiry = if (customGroup == null) entries.first() else entries.minWith(expiryOrder)
}

// All entries in an overview share the same date, so comparing countdowns preserves expiry order.
private val expiryOrder = compareBy<ItemWithExpiry> { it.daysUntilExpiry }.thenBy { it.item.id }

/**
 * A part of the list: the items in one [status], or all of them when [status] is `null`. When
 * products are kept together, a group is in the status of its first item, so it can hold items in
 * other statuses too.
 */
data class ItemSection(
    val status: ExpiryStatus?,
    val groups: List<ItemGroup>,
) {
    /** How many of the section's items are in its status. */
    val itemCount: Int get() = groups.sumOf { group -> group.entries.count { status == null || it.status == status } }
}

data class ItemsOverview(
    /** Items matching every filter of the query, sorted by [sortOrder]. */
    val items: List<ItemWithExpiry>,
    /**
     * The same items to show in the list: under a header per status when sorted by expiry and
     * not filtered by status, and grouped by product. A group goes where its first item sorts, or
     * when products are kept together, where its item that expires first sorts. The user's own
     * groups are always kept together like that.
     */
    val sections: List<ItemSection>,
    /** How many items match the query in each status, ignoring the query's status filter. */
    val statusCounts: Map<ExpiryStatus, Int>,
    /** All active items, before any filtering. */
    val totalActiveCount: Int,
    val sortOrder: ItemSortOrder,
    val today: LocalDate,
)

/** The user's active items, filtered and sorted, and kept up to date as anything changes. */
class ObserveItemsUseCase @Inject constructor(
    private val itemRepository: ItemRepository,
    private val settingsRepository: UserSettingsRepository,
    private val observeToday: ObserveTodayUseCase,
) {
    operator fun invoke(query: Flow<ItemQuery>): Flow<ItemsOverview> = combine(
        itemRepository.observeActiveItems(),
        // A reminder or backup preference change does not affect any of the list's inputs.
        settingsRepository.settings.distinctUntilChanged { old, new ->
            old.sortOrder == new.sortOrder && old.expiringSoonDays == new.expiringSoonDays &&
                old.productGrouping == new.productGrouping && old.keepProductsTogether == new.keepProductsTogether
        },
        observeToday(),
        query,
    ) { items, settings, today, currentQuery ->
        buildItemsOverview(
            items = items,
            query = currentQuery,
            sortOrder = settings.sortOrder,
            today = today,
            expiringSoonDays = settings.expiringSoonDays,
            grouping = settings.productGrouping,
            keepProductsTogether = settings.keepProductsTogether,
        )
    }
}

internal fun buildItemsOverview(
    items: List<Item>,
    query: ItemQuery,
    sortOrder: ItemSortOrder,
    today: LocalDate,
    expiringSoonDays: Int,
    grouping: ProductGrouping = ProductGrouping.NAME,
    keepProductsTogether: Boolean = false,
): ItemsOverview {
    val searchTerms = query.searchText.normalizedForSearch()
        .split(' ')
        .filter { it.isNotEmpty() }

    val matchingExceptStatus = items
        .asSequence()
        .filter { query.categoryId == null || it.category?.id == query.categoryId }
        .filter { query.locationId == null || it.location?.id == query.locationId }
        .filter { query.groupId == null || it.customGroup?.id == query.groupId }
        .filter { it.matchesAll(searchTerms) }
        .map { it.withExpiry(today, expiringSoonDays) }
        .toList()

    val statusCounts = ExpiryStatus.entries.associateWith { status ->
        matchingExceptStatus.count { it.status == status }
    }

    val sortComparator = sortOrder.comparator()
    val visible = matchingExceptStatus
        .filter { query.status == null || it.status == query.status }
        .sortedWith(sortComparator)

    val sections = when {
        !sortOrder.sectionsByStatus || query.status != null ->
            listOf(ItemSection(status = null, groups = visible.grouped(grouping, sectionKey = "all")))

        keepProductsTogether -> visible.grouped(grouping, sectionKey = "together")
            .sortedWith { a, b -> sortComparator.compare(a.next, b.next) }
            .groupBy { it.next.status }
            .map { (status, groups) -> ItemSection(status, groups) }

        else -> visible.sectionsByExpiry(grouping)
    }

    return ItemsOverview(
        items = visible,
        sections = sections,
        statusCounts = statusCounts,
        totalActiveCount = items.size,
        sortOrder = sortOrder,
        today = today,
    )
}

/** Product groups stay in their own section. A custom group can span several statuses. */
private fun List<ItemWithExpiry>.sectionsByExpiry(grouping: ProductGrouping): List<ItemSection> {
    val (custom, other) = partition { it.item.customGroup != null }
    val sections = other.groupBy { it.status }.map { (status, entries) ->
        ItemSection(status, entries.grouped(grouping, sectionKey = status.name))
    }
    // Without custom groups, groupBy already preserves the first appearance of every section and row.
    if (custom.isEmpty()) return sections

    // A custom group belongs to the status of its earliest expiry. For descending sorts the
    // first visible entry may be in a different status. Compute each row's position just once.
    val position = withIndex().associate { (index, entry) -> entry.item.id to index }
    val groups = sections.flatMap { it.groups } + custom.grouped(grouping, sectionKey = "groups")
    return groups.map { group ->
        val first = group.entries.minOf { entry ->
            if (entry.status == group.next.status) position.getValue(entry.item.id) else Int.MAX_VALUE
        }
        first to group
    }.sortedBy { it.first }
        .groupBy({ it.second.next.status }, { it.second })
        .map { (status, rows) -> ItemSection(status, rows) }
}

private val ItemSortOrder.sectionsByStatus: Boolean
    get() = this == ItemSortOrder.EXPIRY_SOONEST || this == ItemSortOrder.EXPIRY_LATEST

/**
 * Groups sorted items by product, or by the user's group for the items in one, keeping the order in
 * which each group first appears. A product's items go soonest to expire first; a user's group keeps
 * its items in the list's order, since they're often different things.
 */
private fun List<ItemWithExpiry>.grouped(
    grouping: ProductGrouping,
    sectionKey: String,
): List<ItemGroup> = groupBy { it.item.groupKey(grouping) }.map { (key, entries) ->
    val customGroup = entries.first().item.customGroup
    ItemGroup(
        key = "$sectionKey/$key",
        entries = if (customGroup != null) entries else entries.sortedWith(expiryOrder),
        customGroup = customGroup,
    )
}

/** What the item is grouped by: the user's group it's in, or else its product. */
private fun Item.groupKey(grouping: ProductGrouping): String =
    customGroup?.let { "\u0001group/${it.id}" } ?: productKey(grouping)

/** What identifies the item's product, as far as [grouping] is concerned. */
private fun Item.productKey(grouping: ProductGrouping): String = when (grouping) {
    ProductGrouping.OFF -> "#$id"
    ProductGrouping.NAME -> productKey(name)
    ProductGrouping.NAME_AND_BRAND -> "${productKey(name)}\u0000${productKey(brand.orEmpty())}"
}

private fun ItemSortOrder.comparator(): Comparator<ItemWithExpiry> {
    val byName = compareBy<ItemWithExpiry> { it.item.name.lowercase(Locale.ROOT) }
    return when (this) {
        ItemSortOrder.EXPIRY_SOONEST ->
            compareBy<ItemWithExpiry> { it.daysUntilExpiry }.then(byName)

        ItemSortOrder.EXPIRY_LATEST ->
            compareByDescending<ItemWithExpiry> { it.daysUntilExpiry }.then(byName)

        ItemSortOrder.NAME ->
            byName.thenBy { it.daysUntilExpiry }

        ItemSortOrder.RECENTLY_ADDED ->
            compareByDescending<ItemWithExpiry> { it.item.createdAt }.thenByDescending { it.item.id }
    }
}

private fun Item.matchesAll(searchTerms: List<String>): Boolean {
    if (searchTerms.isEmpty()) return true
    val text = searchableText()
    return searchTerms.all { it in text }
}

private fun Item.searchableText(): String = listOfNotNull(
    name,
    brand,
    barcode,
    notes,
    category?.name,
    location?.name,
    customGroup?.name,
).joinToString(separator = " ").normalizedForSearch()

private val combiningMarks = "\\p{Mn}+".toRegex()

/** Lower-cases and strips accents, so "creme" finds "Crème fraîche". */
internal fun String.normalizedForSearch(): String =
    Normalizer.normalize(this, Normalizer.Form.NFD)
        .replace(combiningMarks, "")
        .lowercase(Locale.ROOT)
        .trim()
