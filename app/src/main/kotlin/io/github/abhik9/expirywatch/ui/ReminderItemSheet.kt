package io.github.abhik9.expirywatch.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.abhik9.expirywatch.R
import io.github.abhik9.expirywatch.core.model.Item
import io.github.abhik9.expirywatch.core.model.ItemStatus
import io.github.abhik9.expirywatch.core.model.effectiveExpiryDate
import io.github.abhik9.expirywatch.core.notifications.ItemReminderAction
import io.github.abhik9.expirywatch.core.notifications.R as NotificationResources
import io.github.abhik9.expirywatch.core.ui.ItemThumbnail
import io.github.abhik9.expirywatch.core.ui.formatMedium
import io.github.abhik9.expirywatch.core.ui.formatQuantity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/** A null emission means the item was deleted. A null initial value means Room is still loading it. */
private data class ReminderRecord(val item: Item?)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ReminderItemSheet(
    items: Flow<Item?>,
    onAction: (ItemReminderAction) -> Unit,
    onEdit: () -> Unit,
    onDismiss: () -> Unit,
) {
    val record by remember(items) { items.map(::ReminderRecord) }.collectAsStateWithLifecycle(initialValue = null)
    val item = record?.item
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp)
                .padding(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            when {
                record == null -> CircularProgressIndicator()

                item == null || item.status != ItemStatus.ACTIVE -> {
                    Text(stringResource(R.string.reminder_item_unavailable))
                    TextButton(onClick = onDismiss) { Text(stringResource(R.string.reminder_close)) }
                }

                else -> {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(bottom = 8.dp),
                    ) {
                        ItemThumbnail(item)
                        Column {
                            Text(item.name, style = MaterialTheme.typography.titleLarge)
                            Text(
                                stringResource(
                                    R.string.reminder_item_details,
                                    formatQuantity(item.quantity, item.unit),
                                    item.effectiveExpiryDate.formatMedium(),
                                ),
                            )
                        }
                    }
                    Button(onClick = { onAction(ItemReminderAction.USED_UP) }, modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(NotificationResources.string.core_notifications_used_up))
                    }
                    OutlinedButton(
                        onClick = { onAction(ItemReminderAction.THROWN_AWAY) },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(stringResource(NotificationResources.string.core_notifications_thrown_away))
                    }
                    OutlinedButton(
                        onClick = { onAction(ItemReminderAction.SNOOZE) },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(stringResource(NotificationResources.string.core_notifications_snooze_item))
                    }
                    TextButton(onClick = onEdit, modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.reminder_edit_item))
                    }
                }
            }
        }
    }
}
