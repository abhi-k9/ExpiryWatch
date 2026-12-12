package io.github.abhik9.expirywatch.core.domain.usecase

import app.cash.turbine.test
import io.github.abhik9.expirywatch.core.model.CustomGroup
import io.github.abhik9.expirywatch.core.model.ExpiryStatus
import io.github.abhik9.expirywatch.core.model.Item
import io.github.abhik9.expirywatch.core.model.ItemSortOrder
import io.github.abhik9.expirywatch.core.model.ProductGrouping
import io.github.abhik9.expirywatch.core.testing.TestData
import io.github.abhik9.expirywatch.core.testing.TestTime
import io.github.abhik9.expirywatch.core.testing.repository.FakeItemRepository
import io.github.abhik9.expirywatch.core.testing.repository.FakeUserSettingsRepository
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest

class ItemsOverviewTest {
    private val today = TestTime.today

    private val milk = TestData.item(id = 1, name = "Milk", expiresInDays = 1)
    private val yogurt = TestData.item(id = 2, name = "Yogurt", expiresInDays = -2)
    private val apples = TestData.item(id = 3, name = "Apples", expiresInDays = 10, category = TestData.produce)
    private val creme = TestData.item(id = 4, name = "Crème fraîche", expiresInDays = 3, location = TestData.pantry)

    private val all = listOf(milk, yogurt, apples, creme)

    private fun overview(
        query: ItemQuery = ItemQuery(),
        sortOrder: ItemSortOrder = ItemSortOrder.EXPIRY_SOONEST,
        items: List<Item> = all,
        grouping: ProductGrouping = ProductGrouping.NAME,
        keepProductsTogether: Boolean = false,
    ) = buildItemsOverview(items, query, sortOrder, today, expiringSoonDays = 3, grouping, keepProductsTogether)

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun unrelatedPreferencesDoNotRebuildTheInventory() = runTest {
        val settings = FakeUserSettingsRepository()
        val observe = ObserveItemsUseCase(FakeItemRepository(all), settings, ObserveTodayUseCase(TestTime.clock))
        observe(flowOf(ItemQuery())).test {
            assertEquals(4, awaitItem().items.size)
            settings.setRemindersEnabled(!settings.current.remindersEnabled)
            runCurrent()
            expectNoEvents()
            settings.setSortOrder(ItemSortOrder.NAME)
            assertEquals(ItemSortOrder.NAME, awaitItem().sortOrder)
            settings.setExpiringSoonDays(12)
            assertEquals(3, awaitItem().statusCounts[ExpiryStatus.EXPIRING_SOON])
        }
    }

    @Test
    fun computesStatusAndDaysForEachItem() {
        val result = overview().items.associateBy { it.item.id }

        assertEquals(ExpiryStatus.EXPIRING_SOON, result.getValue(1).status)
        assertEquals(1, result.getValue(1).daysUntilExpiry)
        assertEquals(ExpiryStatus.EXPIRED, result.getValue(2).status)
        assertEquals(-2, result.getValue(2).daysUntilExpiry)
        assertEquals(ExpiryStatus.FRESH, result.getValue(3).status)
    }

    @Test
    fun sortsBySoonestExpiryByDefault() {
        assertEquals(listOf("Yogurt", "Milk", "Crème fraîche", "Apples"), overview().items.map { it.item.name })
    }

    @Test
    fun supportsOtherSortOrders() {
        assertEquals(
            listOf("Apples", "Crème fraîche", "Milk", "Yogurt"),
            overview(sortOrder = ItemSortOrder.EXPIRY_LATEST).items.map { it.item.name },
        )
        assertEquals(
            listOf("Apples", "Crème fraîche", "Milk", "Yogurt"),
            overview(sortOrder = ItemSortOrder.NAME).items.map { it.item.name },
        )

        val older = milk.copy(createdAt = Instant.EPOCH)
        val newer = apples.copy(createdAt = TestTime.now)
        assertEquals(
            listOf("Apples", "Milk"),
            overview(sortOrder = ItemSortOrder.RECENTLY_ADDED, items = listOf(older, newer)).items.map { it.item.name },
        )
    }

    @Test
    fun searchIgnoresCaseAndAccentsAndMatchesAllTerms() {
        assertEquals(listOf("Crème fraîche"), overview(ItemQuery(searchText = "CREME")).items.map { it.item.name })
        assertEquals(
            listOf("Crème fraîche"),
            overview(ItemQuery(searchText = "fraiche creme")).items.map { it.item.name },
        )
        assertEquals(emptyList(), overview(ItemQuery(searchText = "creme milk")).items)
    }

    @Test
    fun searchMatchesCategoryAndLocationNames() {
        assertEquals(listOf("Apples"), overview(ItemQuery(searchText = "produce")).items.map { it.item.name })
        assertEquals(listOf("Crème fraîche"), overview(ItemQuery(searchText = "pantry")).items.map { it.item.name })
    }

    @Test
    fun filtersByCategoryLocationAndStatus() {
        assertEquals(listOf(3L), overview(ItemQuery(categoryId = TestData.produce.id)).items.map { it.item.id })
        assertEquals(listOf(4L), overview(ItemQuery(locationId = TestData.pantry.id)).items.map { it.item.id })
        assertEquals(listOf(2L), overview(ItemQuery(status = ExpiryStatus.EXPIRED)).items.map { it.item.id })
    }

    @Test
    fun statusCountsIgnoreTheStatusFilterButRespectOthers() {
        val result = overview(ItemQuery(status = ExpiryStatus.EXPIRED, categoryId = TestData.dairy.id))

        assertEquals(
            mapOf(ExpiryStatus.EXPIRED to 1, ExpiryStatus.EXPIRING_SOON to 2, ExpiryStatus.FRESH to 0),
            result.statusCounts,
        )
        assertEquals(4, result.totalActiveCount)
    }

    private fun ItemsOverview.layout(): List<Pair<ExpiryStatus?, List<List<Long>>>> =
        sections.map { section -> section.status to section.groups.map { group -> group.entries.map { it.item.id } } }

    @Test
    fun sectionsFollowTheStatusesInSortOrder() {
        assertEquals(
            listOf(
                ExpiryStatus.EXPIRED to listOf(listOf(2L)),
                ExpiryStatus.EXPIRING_SOON to listOf(listOf(1L), listOf(4L)),
                ExpiryStatus.FRESH to listOf(listOf(3L)),
            ),
            overview().layout(),
        )
    }

    @Test
    fun itemsOfTheSameProductAreGroupedSoonestFirst() {
        val moreMilk = TestData.item(id = 5, name = " MILK ", expiresInDays = 3)
        val evenMoreMilk = TestData.item(id = 6, name = "milk", expiresInDays = 2)

        val result = overview(items = all + moreMilk + evenMoreMilk)

        val soon = result.sections.single { it.status == ExpiryStatus.EXPIRING_SOON }
        assertEquals(
            listOf(listOf(1L, 6L, 5L), listOf(4L)),
            soon.groups.map { group -> group.entries.map { it.item.id } },
        )
        assertEquals(milk, soon.groups.first().next.item)
        assertEquals(4, soon.itemCount)
    }

    @Test
    fun aProductIsGroupedWithinEachStatusItHasItemsIn() {
        val freshMilk = TestData.item(id = 5, name = "Milk", expiresInDays = 20)
        val staleMilk = TestData.item(id = 6, name = "Milk", expiresInDays = -1)

        val layout = overview(items = listOf(milk, freshMilk, staleMilk)).layout()

        assertEquals(
            listOf(
                ExpiryStatus.EXPIRED to listOf(listOf(6L)),
                ExpiryStatus.EXPIRING_SOON to listOf(listOf(1L)),
                ExpiryStatus.FRESH to listOf(listOf(5L)),
            ),
            layout,
        )
    }

    @Test
    fun withoutStatusSectionsAProductIsOneGroupPlacedByItsFirstItem() {
        val freshMilk = TestData.item(id = 5, name = "Milk", expiresInDays = 20)
        val staleMilk = TestData.item(id = 6, name = "Milk", expiresInDays = -1)
        val items = listOf(milk, apples, freshMilk, staleMilk)

        assertEquals(
            listOf(null to listOf(listOf(3L), listOf(6L, 1L, 5L))),
            overview(sortOrder = ItemSortOrder.NAME, items = items).layout(),
        )
        assertEquals(
            listOf(null to listOf(listOf(6L, 1L, 5L))),
            overview(query = ItemQuery(searchText = "milk"), sortOrder = ItemSortOrder.NAME, items = items).layout(),
        )
        // Filtering by status shows only that status's items, still grouped.
        assertEquals(
            listOf(null to listOf(listOf(1L))),
            overview(query = ItemQuery(status = ExpiryStatus.EXPIRING_SOON), items = items).layout(),
        )
    }

    @Test
    fun groupKeysAreUniqueAcrossSections() {
        val freshMilk = TestData.item(id = 5, name = "Milk", expiresInDays = 20)

        val keys = overview(
            items = listOf(milk, freshMilk),
        ).sections.flatMap { section -> section.groups.map { it.key } }

        assertEquals(2, keys.toSet().size)
    }

    @Test
    fun groupingCanBeTurnedOff() {
        val moreMilk = TestData.item(id = 5, name = "Milk", expiresInDays = 2)

        assertEquals(
            listOf(ExpiryStatus.EXPIRING_SOON to listOf(listOf(1L), listOf(5L))),
            overview(items = listOf(milk, moreMilk), grouping = ProductGrouping.OFF).layout(),
        )
    }

    @Test
    fun groupingCanTellBrandsApart() {
        val ownBrand = TestData.item(id = 5, name = "Milk", expiresInDays = 2).copy(brand = "Farm")
        val sameBrand = TestData.item(id = 6, name = "milk", expiresInDays = 3).copy(brand = " farm ")
        val items = listOf(milk, ownBrand, sameBrand)

        assertEquals(
            listOf(ExpiryStatus.EXPIRING_SOON to listOf(listOf(1L), listOf(5L, 6L))),
            overview(items = items, grouping = ProductGrouping.NAME_AND_BRAND).layout(),
        )
        assertEquals(
            listOf(ExpiryStatus.EXPIRING_SOON to listOf(listOf(1L, 5L, 6L))),
            overview(items = items, grouping = ProductGrouping.NAME).layout(),
        )
    }

    @Test
    fun productsKeptTogetherGoUnderTheStatusOfTheirFirstItem() {
        val freshMilk = TestData.item(id = 5, name = "Milk", expiresInDays = 20)
        val staleMilk = TestData.item(id = 6, name = "Milk", expiresInDays = -1)
        val items = listOf(milk, apples, freshMilk, staleMilk, creme)

        val result = overview(items = items, keepProductsTogether = true)

        assertEquals(
            listOf(
                ExpiryStatus.EXPIRED to listOf(listOf(6L, 1L, 5L)),
                ExpiryStatus.EXPIRING_SOON to listOf(listOf(4L)),
                ExpiryStatus.FRESH to listOf(listOf(3L)),
            ),
            result.layout(),
        )
        // Headers count the items in their own status, like the status summary.
        assertEquals(listOf(1, 1, 1), result.sections.map { it.itemCount })
    }

    @Test
    fun productsKeptTogetherSortByTheirFirstItem() {
        val freshMilk = TestData.item(id = 5, name = "Milk", expiresInDays = 20)
        val items = listOf(milk, freshMilk, creme, apples)

        assertEquals(
            listOf(
                ExpiryStatus.FRESH to listOf(listOf(3L)),
                ExpiryStatus.EXPIRING_SOON to listOf(listOf(4L), listOf(1L, 5L)),
            ),
            overview(items = items, sortOrder = ItemSortOrder.EXPIRY_LATEST, keepProductsTogether = true).layout(),
        )
    }

    @Test
    fun theUsersGroupsFoldTheirItemsIntoOneRowUnderTheStatusOfTheFirstToExpire() {
        val camping = CustomGroup(id = 7, name = "Camping kit", emoji = "⛺")
        val beans = TestData.item(id = 5, name = "Beans", expiresInDays = 200).copy(customGroup = camping)
        val oats = TestData.item(id = 6, name = "Oats", expiresInDays = 2).copy(customGroup = camping)
        val items = all + beans + oats

        val sections = overview(items = items).sections

        assertEquals(
            listOf(
                ExpiryStatus.EXPIRED to listOf("Yogurt"),
                ExpiryStatus.EXPIRING_SOON to listOf("Milk", "Camping kit", "Crème fraîche"),
                ExpiryStatus.FRESH to listOf("Apples"),
            ),
            sections.map { section ->
                section.status to section.groups.map { it.customGroup?.name ?: it.next.item.name }
            },
        )
        val group = sections[1].groups.single { it.customGroup != null }
        assertEquals(listOf("Oats", "Beans"), group.entries.map { it.item.name })
        // Only Oats is expiring soon; Beans is fresh but stays in its group.
        assertEquals(3, sections[1].itemCount)
    }

    @Test
    fun theUsersGroupsFoldWhenFilteredAndAreFoundByName() {
        val camping = CustomGroup(id = 7, name = "Camping kit", emoji = "⛺")
        val beans = TestData.item(id = 5, name = "Beans", expiresInDays = 200).copy(customGroup = camping)
        val oats = TestData.item(id = 6, name = "Oats", expiresInDays = 250).copy(customGroup = camping)

        val fresh = overview(query = ItemQuery(status = ExpiryStatus.FRESH), items = all + beans + oats)
        assertEquals(
            listOf("Apples", "Camping kit"),
            fresh.sections.single().groups.map { it.customGroup?.name ?: it.next.item.name },
        )

        val found = overview(query = ItemQuery(searchText = "camping"), items = all + beans + oats)
        assertEquals(listOf("Beans", "Oats"), found.items.map { it.item.name })
    }

    @Test
    fun aGroupsItemsFollowTheListsOrderWhileTheGroupGoesByItsFirstToExpire() {
        val camping = CustomGroup(id = 7, name = "Camping kit", emoji = "⛺")
        val beans = TestData.item(id = 5, name = "Beans", expiresInDays = 200).copy(customGroup = camping)
        val oats = TestData.item(id = 6, name = "Oats", expiresInDays = 2).copy(customGroup = camping)
        val apricots = TestData.item(id = 7, name = "Apricots", expiresInDays = 100).copy(customGroup = camping)

        val byName = overview(sortOrder = ItemSortOrder.NAME, items = listOf(beans, oats, apricots))
        val group = byName.sections.single().groups.single()
        assertEquals(listOf("Apricots", "Beans", "Oats"), group.entries.map { it.item.name })
        assertEquals("Oats", group.next.item.name)

        val byExpiry = overview(items = listOf(beans, oats, apricots)).sections.single()
        assertEquals(ExpiryStatus.EXPIRING_SOON, byExpiry.status)
        assertEquals(listOf("Oats", "Apricots", "Beans"), byExpiry.groups.single().entries.map { it.item.name })
    }

    @Test
    fun filtersByGroup() {
        val camping = CustomGroup(id = 7, name = "Camping kit", emoji = "⛺")
        val beans = TestData.item(id = 5, name = "Beans", expiresInDays = 200).copy(customGroup = camping)

        val result = overview(query = ItemQuery(groupId = 7), items = all + beans)

        assertEquals(listOf("Beans"), result.items.map { it.item.name })
        assertEquals(true, ItemQuery(groupId = 7).hasFilters)
    }
}
