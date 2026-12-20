package io.github.abhik9.expirywatch.core.domain.usecase

import io.github.abhik9.expirywatch.core.domain.repository.CategoryRepository
import io.github.abhik9.expirywatch.core.domain.repository.CustomGroupRepository
import io.github.abhik9.expirywatch.core.domain.repository.ItemRepository
import io.github.abhik9.expirywatch.core.domain.repository.StorageLocationRepository
import io.github.abhik9.expirywatch.core.model.Category
import io.github.abhik9.expirywatch.core.model.CustomGroup
import io.github.abhik9.expirywatch.core.model.Item
import io.github.abhik9.expirywatch.core.model.StorageLocation
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import javax.inject.Inject
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine

/**
 * A small index per label type. Build it once per inventory emission and reuse it for the
 * full picker and recent shortcuts. Its size depends on distinct labels, not package count.
 */
internal class LabelUsage {
    private class Stats(var count: Int, var last: Instant)

    private val stats = mutableMapOf<Long, Stats>()

    fun record(id: Long?, at: Instant) {
        if (id == null) return
        val entry = stats.getOrPut(id) { Stats(0, at) }
        entry.count++
        if (at > entry.last) entry.last = at
    }

    /** Stable sorts preserve the repository's alphabetical order for ties and unused labels. */
    fun <T> ordered(labels: List<T>, id: (T) -> Long): List<T> {
        val used = labels.filter { id(it) in stats }
        val often = used.sortedWith(
            compareByDescending<T> { stats.getValue(id(it)).count }.thenByDescending { stats.getValue(id(it)).last },
        ).take(MOST_OFTEN)
        val top = often + recent(used.filterNot { it in often }, id)
        return top + labels.filterNot { it in top }
    }

    fun <T> recent(labels: List<T>, id: (T) -> Long): List<T> = labels.filter { id(it) in stats }
        .sortedByDescending { stats.getValue(id(it)).last }
        .take(MOST_RECENT)

    private companion object {
        const val MOST_OFTEN = 2
        const val MOST_RECENT = 3
    }
}

private class InventoryUsage {
    val categories = LabelUsage()
    val locations = LabelUsage()
    val groups = LabelUsage()

    fun record(item: Item) {
        categories.record(item.category?.id, item.updatedAt)
        locations.record(item.location?.id, item.updatedAt)
        groups.record(item.customGroup?.id, item.updatedAt)
    }
}

/** Categories, locations and groups ordered by [LabelUsage.ordered], plus recent category shortcuts. */
data class LabelsByUse(
    val categories: List<Category> = emptyList(),
    val locations: List<StorageLocation> = emptyList(),
    val groups: List<CustomGroup> = emptyList(),
    /** Recently used categories for shortcuts beside the category field. */
    val recentCategories: List<Category> = emptyList(),
)

/**
 * The labels to pick from for an item, the ones used most and lately first. Uses are counted on
 * the items in stock and those finished in the last year.
 */
class ObserveLabelsByUseUseCase @Inject constructor(
    private val categoryRepository: CategoryRepository,
    private val locationRepository: StorageLocationRepository,
    private val groupRepository: CustomGroupRepository,
    private val itemRepository: ItemRepository,
    private val clock: Clock,
) {
    operator fun invoke(): Flow<LabelsByUse> {
        val usage = combine(
            itemRepository.observeActiveItems(),
            itemRepository.observeFinishedItems(since = LocalDate.now(clock).minusDays(LOOK_BACK_DAYS)),
        ) { active, finished ->
            InventoryUsage().apply {
                active.forEach(::record)
                finished.forEach(::record)
            }
        }
        return combine(
            categoryRepository.observeCategories(),
            locationRepository.observeLocations(),
            groupRepository.observeGroups(),
            usage,
        ) { categories, locations, groups, index ->
            LabelsByUse(
                categories = index.categories.ordered(categories) { it.id },
                locations = index.locations.ordered(locations) { it.id },
                groups = index.groups.ordered(groups) { it.id },
                recentCategories = index.categories.recent(categories) { it.id },
            )
        }
    }

    private companion object {
        const val LOOK_BACK_DAYS = 365L
    }
}
