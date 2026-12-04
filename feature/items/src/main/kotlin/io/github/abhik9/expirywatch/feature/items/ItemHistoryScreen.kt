package io.github.abhik9.expirywatch.feature.items

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.AddShoppingCart
import androidx.compose.material.icons.outlined.Restore
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import io.github.abhik9.expirywatch.core.designsystem.component.EmptyState
import io.github.abhik9.expirywatch.core.model.Item
import io.github.abhik9.expirywatch.core.model.ItemStatus
import io.github.abhik9.expirywatch.core.ui.formatMedium
import io.github.abhik9.expirywatch.core.ui.formatQuantity

/** The same stored inventory rows that feed Insights. Buying again leaves the outcome intact. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ItemHistoryScreen(
    items: List<Item>?,
    snackbarHostState: SnackbarHostState,
    onBack: () -> Unit,
    onAdd: (Item) -> Unit,
    onRestore: (Item) -> Unit,
) {
    BackHandler(onBack = onBack)
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.feature_items_history)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.feature_items_back))
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { padding ->
        when {
            items == null -> Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }

            items.isEmpty() -> EmptyState(
                emoji = "🧺",
                title = stringResource(R.string.feature_items_history_empty),
                message = stringResource(R.string.feature_items_history_hint),
                modifier = Modifier.padding(padding),
            )

            else -> LazyColumn(contentPadding = padding) {
                items(items, key = { it.id }) { item ->
                    val outcome = stringResource(
                        if (item.status == ItemStatus.WASTED) {
                            R.string.feature_items_action_wasted
                        } else {
                            R.string.feature_items_action_consumed
                        },
                    )
                    ListItem(
                        headlineContent = { Text(item.name) },
                        supportingContent = {
                            Text(
                                listOfNotNull(
                                    outcome,
                                    item.finishedDate?.formatMedium(),
                                    formatQuantity(item.quantity, item.unit),
                                )
                                    .joinToString(" · "),
                            )
                        },
                        trailingContent = {
                            Row {
                                IconButton(onClick = { onRestore(item) }) {
                                    Icon(
                                        Icons.Outlined.Restore,
                                        stringResource(R.string.feature_items_history_restore, item.name),
                                    )
                                }
                                IconButton(onClick = { onAdd(item) }) {
                                    Icon(
                                        Icons.Outlined.AddShoppingCart,
                                        stringResource(R.string.feature_items_history_add, item.name),
                                    )
                                }
                            }
                        },
                    )
                }
            }
        }
    }
}
