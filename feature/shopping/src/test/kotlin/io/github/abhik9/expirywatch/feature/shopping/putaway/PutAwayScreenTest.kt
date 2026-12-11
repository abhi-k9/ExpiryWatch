package io.github.abhik9.expirywatch.feature.shopping.putaway

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import io.github.abhik9.expirywatch.core.domain.shopping.PutAwayDraft
import io.github.abhik9.expirywatch.core.testing.TestData
import io.github.abhik9.expirywatch.core.testing.TestTime
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w320dp-h480dp")
class PutAwayScreenTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun savingRevealsTheFirstSelectedRowMissingAnExpiryDate() {
        val rows = (1..20).map { number ->
            val bought = TestData.shoppingItem(id = number.toLong(), name = "Product $number")
            PutAwayRow(PutAwayDraft(bought, TestTime.today.takeUnless { number == 20 }, location = null))
        }
        var state by mutableStateOf(PutAwayState.Editing(rows))
        compose.setContent {
            PutAwayScreen(
                state = state,
                locations = emptyList(),
                onIncludedChange = { _, _ -> },
                onExpiryDateChange = { _, _ -> },
                onLocationChange = { _, _ -> },
                onSave = { state = state.copy(showErrors = true) },
                onDismissSaveError = {},
                onClose = {},
                onShowItems = {},
            )
        }

        compose.onNodeWithText("Product 20").assertDoesNotExist()
        compose.onNode(hasText("Put away") and hasClickAction()).performClick()
        compose.onNodeWithText("Product 20").assertIsDisplayed()
        compose.onNode(SemanticsMatcher.expectValue(SemanticsProperties.Error, "Set a date")).assertIsDisplayed()
    }
}
