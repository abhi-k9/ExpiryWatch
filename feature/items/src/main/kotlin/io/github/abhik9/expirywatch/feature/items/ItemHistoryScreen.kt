package io.github.abhik9.expirywatch.feature.items

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.AddShoppingCart
import androidx.compose.material.icons.outlined.Restore
import androidx.compose.material.icons.outlined.Search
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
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
    searchText: String,
    onSearchTextChange: (String) -> Unit,
    snackbarHostState: SnackbarHostState,
    onBack: () -> Unit,
    onAdd: (Item) -> Unit,
    onRestore: (Item) -> Unit,
) {
    var searching by rememberSaveable { mutableStateOf(searchText.isNotEmpty()) }
    val closeSearch: () -> Unit = {
        searching = false
        onSearchTextChange("")
    }
    BackHandler(onBack = if (searching) closeSearch else onBack)
    Scaffold(
        modifier = Modifier.imePadding(),
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.feature_items_history)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.feature_items_back))
                    }
                },
                actions = {
                    if (!searching && !items.isNullOrEmpty()) {
                        IconButton(onClick = { searching = true }) {
                            Icon(Icons.Outlined.Search, stringResource(R.string.feature_items_search))
                        }
                    }
                },
            )
        },
        bottomBar = {
            if (searching) ItemsSearchBar(searchText, onSearchTextChange, onClose = closeSearch)
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { padding ->
        when {
            items == null -> Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }

            items.isEmpty() && searchText.isNotBlank() -> EmptyState(
                emoji = "🔎",
                title = stringResource(R.string.feature_items_no_results_title),
                message = stringResource(R.string.feature_items_history_no_results),
                modifier = Modifier.padding(padding),
            )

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
                    // Two batches may have the same product name. Give the action buttons the
                    // same brand information as the visible label for screen reader users.
                    val label = listOfNotNull(item.name, item.brand?.takeIf { it.isNotBlank() }).joinToString(" · ")
                    ListItem(
                        headlineContent = { Text(label) },
                        supportingContent = {
                            Text(
                                listOfNotNull(
                                    outcome,
                                    item.location?.name,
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
                                        stringResource(R.string.feature_items_history_restore, label),
                                    )
                                }
                                IconButton(onClick = { onAdd(item) }) {
                                    Icon(
                                        Icons.Outlined.AddShoppingCart,
                                        stringResource(R.string.feature_items_history_add, label),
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
