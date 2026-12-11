package io.github.abhik9.expirywatch.ui

import android.app.Application
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import io.github.abhik9.expirywatch.core.model.Item
import io.github.abhik9.expirywatch.core.model.ItemStatus
import io.github.abhik9.expirywatch.core.notifications.ItemReminderAction
import java.time.LocalDate
import kotlin.test.assertEquals
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, qualifiers = "w320dp-h480dp")
class ReminderItemSheetTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun offersImmediateActionsAndHandlesAnItemFinishedElsewhere() {
        val milk = Item(id = 7, name = "Milk", expiryDate = LocalDate.of(2026, 7, 1))
        val items = MutableStateFlow<Item?>(milk)
        val actions = mutableListOf<ItemReminderAction>()
        compose.setContent {
            ReminderItemSheet(items, onAction = { actions.add(it) }, onEdit = {}, onDismiss = {})
        }

        compose.onNodeWithText("Milk").assertIsDisplayed()
        compose.onNodeWithText("Used up").assertIsDisplayed().performClick()
        compose.onNodeWithText("Thrown away").assertIsDisplayed().performClick()
        assertEquals(listOf(ItemReminderAction.USED_UP, ItemReminderAction.THROWN_AWAY), actions)

        compose.runOnIdle { items.value = milk.copy(status = ItemStatus.CONSUMED) }
        compose.onNodeWithText("This item is no longer in stock.").assertIsDisplayed()
        compose.onNodeWithText("Used up").assertDoesNotExist()
    }
}
