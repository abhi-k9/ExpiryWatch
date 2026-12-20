package io.github.abhik9.expirywatch.core.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import io.github.abhik9.expirywatch.core.common.diagnostics.EventLog
import io.github.abhik9.expirywatch.core.data.repository.RoomBackupRepository
import io.github.abhik9.expirywatch.core.data.repository.RoomCategoryRepository
import io.github.abhik9.expirywatch.core.data.repository.RoomCustomGroupRepository
import io.github.abhik9.expirywatch.core.data.repository.RoomItemRepository
import io.github.abhik9.expirywatch.core.data.repository.RoomProductHistoryRepository
import io.github.abhik9.expirywatch.core.data.repository.RoomShoppingRepository
import io.github.abhik9.expirywatch.core.data.repository.RoomStorageLocationRepository
import io.github.abhik9.expirywatch.core.database.ExpiryWatchDatabase
import io.github.abhik9.expirywatch.core.database.model.asEntity
import io.github.abhik9.expirywatch.core.domain.backup.BackupSnapshot
import io.github.abhik9.expirywatch.core.domain.shopping.AddToShoppingListUseCase
import io.github.abhik9.expirywatch.core.domain.shopping.ObserveKnownProductsUseCase
import io.github.abhik9.expirywatch.core.domain.shopping.PutAwayDraft
import io.github.abhik9.expirywatch.core.domain.shopping.PutAwayUseCase
import io.github.abhik9.expirywatch.core.domain.shopping.ShoppingEntry
import io.github.abhik9.expirywatch.core.domain.usecase.AdditionalDate
import io.github.abhik9.expirywatch.core.domain.usecase.SaveItemResult
import io.github.abhik9.expirywatch.core.domain.usecase.SaveItemUseCase
import io.github.abhik9.expirywatch.core.model.Category
import io.github.abhik9.expirywatch.core.model.CustomGroup
import io.github.abhik9.expirywatch.core.model.Item
import io.github.abhik9.expirywatch.core.model.ItemStatus
import io.github.abhik9.expirywatch.core.model.ProductInfo
import io.github.abhik9.expirywatch.core.model.ProductSource
import io.github.abhik9.expirywatch.core.model.ShoppingItem
import io.github.abhik9.expirywatch.core.model.StorageLocation
import io.github.abhik9.expirywatch.core.model.UserSettings
import io.github.abhik9.expirywatch.core.testing.TestData
import io.github.abhik9.expirywatch.core.testing.TestTime
import io.github.abhik9.expirywatch.core.testing.diagnostics.RecordingEventLog
import io.github.abhik9.expirywatch.core.testing.repository.FakeUserSettingsRepository
import java.io.IOException
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class RoomRepositoriesTest {
    private val databases = mutableListOf<ExpiryWatchDatabase>()

    private fun newDatabase(): ExpiryWatchDatabase = Room.inMemoryDatabaseBuilder(
        ApplicationProvider.getApplicationContext<Context>(),
        ExpiryWatchDatabase::class.java,
    ).allowMainThreadQueries().build().also(databases::add)

    @After
    fun tearDown() = databases.forEach { it.close() }

    @Test
    fun itemsAreInsertedThenUpdated() = runTest {
        val database = newDatabase()
        val items = RoomItemRepository(database, EventLog.NONE)

        val id = items.upsert(TestData.item(name = "Milk", category = null, location = null))
        items.upsert(items.observeItem(id).first()!!.copy(name = "Oat milk"))

        assertEquals(listOf("Oat milk"), items.getActiveItems().map { it.name })
    }

    @Test
    fun aStaleEditorSaveCannotUndoAFinishOrClearASnooze() = runTest {
        val db = newDatabase()
        val items = RoomItemRepository(db, EventLog.NONE)
        val save = SaveItemUseCase(items, TestTime.clock)
        val id = items.upsert(TestData.item(category = null, location = null))
        val draft = items.getActiveItems().single()
        items.snoozeReminders(listOf(id), TestTime.today.plusDays(7))
        items.updateStatus(id, ItemStatus.WASTED, TestTime.today)

        assertEquals(SaveItemResult.Conflict, save(draft.copy(name = "Updated"), original = draft))
        val after = items.observeItem(id).first()!!
        assertEquals(ItemStatus.WASTED, after.status)
        assertEquals(TestTime.today, after.finishedDate)
        assertEquals(TestTime.today.plusDays(7), after.remindersSnoozedUntil)
    }

    @Test
    fun aDeletedDraftCannotCreateExtraPackagesOrBarcodeHistory() = runTest {
        val db = newDatabase()
        val items = RoomItemRepository(db, EventLog.NONE)
        val history = RoomProductHistoryRepository(db.productDao())
        val save = SaveItemUseCase(items, TestTime.clock)
        val id = items.upsert(TestData.item(category = null, location = null))
        val draft = items.getActiveItems().single()
        val changed = draft.copy(barcode = "12345678")
        items.delete(id)

        val result = save(changed, listOf(AdditionalDate(TestTime.today, 3.0)), original = draft)
        assertEquals(SaveItemResult.Conflict, result)
        assertTrue(items.getActiveItems().isEmpty())
        assertEquals(null, history.find("12345678"))
    }

    @Test
    fun onlyTheFirstEditOfTheSameSnapshotCanAddPackages() = runTest {
        val db = newDatabase()
        val items = RoomItemRepository(db, EventLog.NONE)
        val save = SaveItemUseCase(items, TestTime.clock)
        val id = items.upsert(TestData.item(category = null, location = null))
        val draft = items.getActiveItems().single()
        val extra = listOf(AdditionalDate(TestTime.today.plusDays(1), 2.0))
        assertEquals(SaveItemResult.Saved(id), save(draft.copy(name = "First edit"), extra, original = draft))
        assertEquals(SaveItemResult.Conflict, save(draft.copy(name = "Second edit"), extra, original = draft))
        assertEquals(listOf("First edit", "First edit"), items.getActiveItems().map { it.name })
    }

    @Test
    fun severalItemsAreSavedTogetherOrNotAtAll() = runTest {
        val db = newDatabase()
        val items = RoomItemRepository(db, EventLog.NONE)
        val milk = TestData.item(name = "Milk", category = null, location = null)
        val id = items.save(null, milk, listOf(milk.copy(expiryDate = TestTime.today)), null)
        val rows = items.getActiveItems()
        assertTrue(rows.any { it.id == id })
        assertEquals(2, rows.map { it.id }.distinct().size)

        // A stale label on a later package must roll back the primary insert.
        val missingCategory = Category(id = 999, name = "Gone", emoji = "❓")
        val bread = milk.copy(name = "Bread")
        assertFailsWith<IOException> {
            items.save(null, bread, listOf(bread.copy(category = missingCategory)), null)
        }
        assertEquals(rows, items.getActiveItems())

        // Force the last write to fail, after all packages have been inserted.
        db.openHelper.writableDatabase.execSQL(
            "CREATE TRIGGER fail_product BEFORE INSERT ON products BEGIN SELECT RAISE(ABORT, 'test'); END",
        )
        val save = SaveItemUseCase(items, TestTime.clock)
        assertFailsWith<IOException> { save(bread.copy(barcode = "123")) }
        assertEquals(rows, items.getActiveItems())
        assertNull(db.productDao().find("123"))
    }

    @Test
    fun concurrentRestocksMergeQuantitiesAndEachCountsInShoppingHistory() = runTest {
        val db = newDatabase()
        val shopping = RoomShoppingRepository(db, EventLog.NONE)
        val items = RoomItemRepository(db, EventLog.NONE)
        val list = shopping.createList("Groceries", TestTime.now)
        val add =
            AddToShoppingListUseCase(
                shopping,
                ObserveKnownProductsUseCase(shopping, items, TestTime.clock),
                TestTime.clock,
            )

        val first = launch { add(list, ShoppingEntry(name = "Rice", quantity = 2.0)) }
        val second = launch { add(list, ShoppingEntry(name = "Rice", quantity = 3.0)) }
        first.join()
        second.join()

        assertEquals(5.0, shopping.getItems(list).single().quantity)
        assertEquals(2, shopping.findInHistory("rice")?.timesAdded)
    }

    @Test
    fun failedShoppingBatchLeavesNeitherRowsNorHistory() = runTest {
        val db = newDatabase()
        val shopping = RoomShoppingRepository(db, EventLog.NONE)
        val items = RoomItemRepository(db, EventLog.NONE)
        val list = shopping.createList("Groceries", TestTime.now)
        val add = AddToShoppingListUseCase(
            shopping,
            ObserveKnownProductsUseCase(shopping, items, TestTime.clock),
            TestTime.clock,
        )
        val rice = ShoppingEntry(name = "Rice")
        val stale = ShoppingEntry(name = "Milk", category = TestData.dairy)
        assertFailsWith<IOException> { add.addAllIfListExists(list, listOf(rice, stale)) }
        assertTrue(shopping.getItems(list).isEmpty())
        assertNull(shopping.findInHistory("Rice"))
        add.addAllIfListExists(list, listOf(rice, rice))
        assertEquals(2.0, shopping.getItems(list).single().quantity)
        assertEquals(2, shopping.findInHistory("Rice")?.timesAdded)
    }

    @Test
    fun failedPutAwayRollsBackInventoryAndBarcodeHistoryAndCanBeRetried() = runTest {
        val db = newDatabase()
        val items = RoomItemRepository(db, EventLog.NONE)
        val shopping = RoomShoppingRepository(db, EventLog.NONE)
        val products = RoomProductHistoryRepository(db.productDao())
        val putAway = PutAwayUseCase(SaveItemUseCase(items, TestTime.clock), shopping)
        val listId = shopping.createList("Cart", TestTime.now)
        for (name in listOf("Tea", "Coffee")) {
            shopping.upsertItem(
                TestData.shoppingItem(name = name, listId = listId, category = null, checkedAt = TestTime.now)
                    .copy(barcode = name),
            )
        }
        val drafts = shopping.getItems(listId).map { PutAwayDraft(it, TestTime.today, null) }
        // Simulate the selected storage location being deleted after the form opened.
        val stale = drafts.last().copy(location = TestData.fridge)
        assertFailsWith<IOException> { putAway(listOf(drafts.first(), stale)) }
        assertTrue(items.getActiveItems().isEmpty())
        assertEquals(null, products.find(drafts.first().bought.name))
        assertEquals(2, shopping.getItems(listId).size)

        val attempts = List(2) { async { putAway(drafts) } }
        assertEquals(listOf(0, 2), attempts.map { it.await() }.sorted())
        assertEquals(2, items.getActiveItems().size)
        assertTrue(shopping.getItems(listId).isEmpty())
    }

    @Test
    fun shoppingHistoryCountsAdditionsAndKeepsTheCategory() = runTest {
        val database = newDatabase()
        val dairyId = RoomCategoryRepository(database.categoryDao()).upsert(Category(name = "Dairy", emoji = "🧀"))
        val dairy = Category(dairyId, "Dairy", "🧀")
        val shopping = RoomShoppingRepository(database, EventLog.NONE)

        shopping.rememberAdded("Milk", dairy, TestTime.now)
        shopping.rememberAdded(" oat MILK ", null, TestTime.now)
        shopping.rememberAdded(" MILK ", null, TestTime.now.plusSeconds(60))

        val milk = shopping.findInHistory("milk")!!
        assertEquals("MILK", milk.name)
        assertEquals(dairy, milk.category)
        assertEquals(2, milk.timesAdded)
        assertEquals(TestTime.now.plusSeconds(60), milk.lastAddedAt)
        assertEquals(listOf("MILK", "oat MILK"), shopping.observeHistory().first().map { it.name })
    }

    @Test
    fun shoppingHistoryLearnsANewNameOrCategoryWithoutCountingIt() = runTest {
        val database = newDatabase()
        val dairyId = RoomCategoryRepository(database.categoryDao()).upsert(Category(name = "Dairy", emoji = "🧀"))
        val dairy = Category(dairyId, "Dairy", "🧀")
        val shopping = RoomShoppingRepository(database, EventLog.NONE)
        shopping.rememberAdded("milk", null, TestTime.now)

        shopping.rememberProduct("Milk", dairy, TestTime.now.plusSeconds(60))
        shopping.rememberProduct("Oat milk", null, TestTime.now.plusSeconds(60))

        val milk = shopping.findInHistory("milk")!!
        assertEquals("Milk", milk.name)
        assertEquals(dairy, milk.category)
        assertEquals(1, milk.timesAdded)
        assertEquals(TestTime.now, milk.lastAddedAt)
        assertEquals(1, shopping.findInHistory("oat milk")?.timesAdded)
    }

    @Test
    fun itemsPutBackOnADeletedListStayDeleted() = runTest {
        val shopping = RoomShoppingRepository(newDatabase(), EventLog.NONE)
        val groceries = shopping.createList("Groceries", TestTime.now)
        val pharmacy = shopping.createList("Pharmacy", TestTime.now)
        shopping.upsertItem(ShoppingItem(listId = groceries, name = "Milk", createdAt = TestTime.now))
        shopping.upsertItem(ShoppingItem(listId = pharmacy, name = "Plasters", createdAt = TestTime.now))
        val removed = shopping.getItems(groceries) + shopping.getItems(pharmacy)
        shopping.deleteItems(removed.map { it.id })

        // Undoing the removal after the list itself was deleted.
        shopping.deleteList(groceries)
        shopping.restoreItems(removed)

        assertEquals(listOf("Plasters"), shopping.getItems(pharmacy).map { it.name })
        assertEquals(emptyList(), shopping.getItems(groceries))
    }

    @Test
    fun shoppingChangesAreRecordedByIdOnly() = runTest {
        val log = RecordingEventLog()
        val shopping = RoomShoppingRepository(newDatabase(), log)

        val list = shopping.createList("Groceries", TestTime.now)
        val milk = shopping.upsertItem(ShoppingItem(listId = list, name = "Milk", createdAt = TestTime.now))
        shopping.setChecked(listOf(milk), TestTime.now)
        shopping.deleteItems(listOf(milk))

        assertEquals(
            listOf(
                "shopping: created list #$list",
                "shopping: added #$milk to list #$list",
                "shopping: checked #$milk",
                "shopping: removed #$milk",
            ),
            log.messages,
        )
    }

    @Test
    fun remindersAreSnoozedAndResumed() = runTest {
        val log = RecordingEventLog()
        val items = RoomItemRepository(newDatabase(), log)
        val milk = items.upsert(TestData.item(name = "Milk", category = null, location = null))
        val bread = items.upsert(TestData.item(name = "Bread", category = null, location = null))

        items.snoozeReminders(listOf(milk, bread), TestTime.today.plusDays(3))
        items.snoozeReminders(listOf(bread), Item.SNOOZED_INDEFINITELY)
        items.snoozeReminders(listOf(milk), null)

        assertEquals(
            mapOf("Milk" to null, "Bread" to Item.SNOOZED_INDEFINITELY),
            items.getActiveItems().associate { it.name to it.remindersSnoozedUntil },
        )
        assertEquals(
            listOf(
                "items: reminders for #$milk, #$bread snoozed until 2026-03-13",
                "items: reminders for #$bread snoozed indefinitely",
                "items: reminders for #$milk resumed",
            ),
            log.messages.drop(2),
        )
    }

    @Test
    fun itemChangesAreRecordedByIdOnly() = runTest {
        val log = RecordingEventLog()
        val items = RoomItemRepository(newDatabase(), log)

        val id = items.upsert(TestData.item(name = "Milk", category = null, location = null))
        items.updateStatus(id, ItemStatus.CONSUMED, TestTime.today)
        items.delete(id)

        assertEquals(
            listOf("items: added #$id, expires 2026-03-15", "items: #$id is now CONSUMED", "items: deleted #$id"),
            log.messages,
        )
    }

    @Test
    fun diagnosticsCountWhatIsStored() = runTest {
        val database = newDatabase()
        val items = RoomItemRepository(database, EventLog.NONE)
        items.upsert(TestData.item(name = "Milk", category = null, location = null))
        val finished = items.upsert(TestData.item(name = "Bread", category = null, location = null))
        items.updateStatus(finished, ItemStatus.WASTED, TestTime.today)
        val section = DataDiagnosticsSection(
            database.itemDao(),
            database.categoryDao(),
            database.locationDao(),
            database.productDao(),
            database.shoppingDao(),
            FakeUserSettingsRepository(
                UserSettings(
                    autoBackupFolder = "content://tree/primary%3ADocuments%2FPrivate",
                    dismissedRestockSuggestions = setOf("eggs|2026-03-08"),
                ),
            ),
        )

        val lines = section.describe()

        assertEquals("Items: 1 active, 0 used up, 1 thrown away", lines[0])
        assertEquals("Categories: 0, locations: 0, remembered products: 0", lines[1])
        assertEquals("Shopping lists: 0, with 0 items", lines[2])
        assertTrue("Automatic backups: on, last run: none" in lines)
        assertTrue("Dismissed restock suggestions: 1" in lines)
        // Counts only, nothing the user entered or picked.
        assertFalse(lines.any { "Milk" in it || "Bread" in it || "eggs" in it || "Private" in it })
    }

    @Test
    fun categoriesAreSortedByName() = runTest {
        val categories = RoomCategoryRepository(newDatabase().categoryDao())
        categories.upsert(Category(name = "Snacks", emoji = "🍫"))
        categories.upsert(Category(name = "bakery", emoji = "🍞"))
        categories.upsert(Category(name = "Dairy", emoji = "🧀"))

        assertEquals(listOf("bakery", "Dairy", "Snacks"), categories.observeCategories().first().map { it.name })
    }

    @Test
    fun backupRestoresEverythingIntoAnotherDatabase() = runTest {
        val source = newDatabase()
        val categoryId = RoomCategoryRepository(source.categoryDao()).upsert(Category(name = "Dairy", emoji = "🧀"))
        val locationId = RoomStorageLocationRepository(source.locationDao())
            .upsert(StorageLocation(name = "Fridge", emoji = "🧊"))
        val dairy = Category(categoryId, "Dairy", "🧀")
        val fridge = StorageLocation(locationId, "Fridge", "🧊")
        val camping =
            CustomGroup(
                RoomCustomGroupRepository(
                    source.customGroupDao(),
                ).upsert(CustomGroup(name = "Camping kit", emoji = "⛺")),
                "Camping kit",
                "⛺",
            )
        val sourceItems = RoomItemRepository(source, EventLog.NONE)
        sourceItems.upsert(
            TestData.item(
                name = "Milk",
                category = dairy,
                location = fridge,
            ).copy(barcode = "123", customGroup = camping),
        )
        val finishedId = sourceItems.upsert(TestData.item(name = "Spinach", category = null, location = null))
        sourceItems.updateStatus(finishedId, ItemStatus.WASTED, TestTime.today)
        source.productDao().upsert(
            ProductInfo(
                barcode = "123",
                name = "Milk",
                categoryId = categoryId,
                source = ProductSource.HISTORY,
            ).asEntity(),
        )
        val sourceShopping = RoomShoppingRepository(source, EventLog.NONE)
        val groceries = sourceShopping.createList("Groceries", TestTime.now)
        sourceShopping.upsertItem(
            ShoppingItem(
                listId = groceries,
                name = "Butter",
                category = dairy,
                location = fridge,
                note = "unsalted",
                createdAt = TestTime.now,
            ),
        )
        sourceShopping.rememberAdded("Butter", dairy, TestTime.now)

        val snapshot = RoomBackupRepository(source).createSnapshot()
        val target = newDatabase()
        // Pre-existing data in the target is replaced, not merged.
        RoomCategoryRepository(target.categoryDao()).upsert(Category(name = "Stale", emoji = "❓"))
        RoomShoppingRepository(target, EventLog.NONE).createList("Stale list", TestTime.now)
        RoomBackupRepository(target).restore(snapshot)

        assertEquals(snapshot, RoomBackupRepository(target).createSnapshot())
        assertEquals(
            listOf("Dairy"),
            RoomCategoryRepository(target.categoryDao()).observeCategories().first().map { it.name },
        )
        val targetShopping = RoomShoppingRepository(target, EventLog.NONE)
        assertEquals(listOf("Groceries"), targetShopping.getLists().map { it.name })
        val butter = targetShopping.getItems(groceries).single()
        assertEquals(Triple("Butter", dairy, fridge), Triple(butter.name, butter.category, butter.location))
        assertEquals(dairy, targetShopping.findInHistory("butter")?.category)
        val restoredMilk = RoomItemRepository(target, EventLog.NONE).getActiveItems().single()
        assertEquals(dairy, restoredMilk.category)
        assertEquals(fridge, restoredMilk.location)
        assertEquals(camping, restoredMilk.customGroup)
        assertEquals("Milk", RoomProductHistoryRepository(target.productDao()).find("123")?.name)
    }

    @Test
    fun restoringABackupFromBeforeShoppingListsKeepsTheCurrentOnes() = runTest {
        val database = newDatabase()
        val categories = RoomCategoryRepository(database.categoryDao())
        val oldDairy = Category(categories.upsert(Category(name = "Dairy", emoji = "🧀")), "Dairy", "🧀")
        val snacks = Category(categories.upsert(Category(name = "Snacks", emoji = "🍫")), "Snacks", "🍫")
        val shopping = RoomShoppingRepository(database, EventLog.NONE)
        val list = shopping.createList("Groceries", TestTime.now)
        shopping.upsertItem(ShoppingItem(listId = list, name = "Milk", category = oldDairy, createdAt = TestTime.now))
        shopping.upsertItem(ShoppingItem(listId = list, name = "Crisps", category = snacks, createdAt = TestTime.now))
        shopping.rememberAdded("Milk", oldDairy, TestTime.now)

        // The backup has its own Dairy, under another id, and no Snacks.
        val dairy = Category(id = 40, name = "Dairy", emoji = "🥛")
        RoomBackupRepository(database).restore(
            BackupSnapshot(
                categories = listOf(dairy),
                locations = emptyList(),
                items = emptyList(),
                products = emptyList(),
            ),
        )

        assertEquals(listOf("Groceries"), shopping.getLists().map { it.name })
        assertEquals(
            mapOf("Milk" to dairy, "Crisps" to null),
            shopping.getItems(list).associate { it.name to it.category },
        )
        assertEquals(dairy, shopping.findInHistory("milk")?.category)
    }
}
