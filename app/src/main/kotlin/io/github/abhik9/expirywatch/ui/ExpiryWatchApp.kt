package io.github.abhik9.expirywatch.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfoV2
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteScaffold
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteScaffoldDefaults
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteType
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.core.content.ContextCompat
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay
import io.github.abhik9.expirywatch.core.common.navigation.DeepLink
import io.github.abhik9.expirywatch.core.model.Item
import io.github.abhik9.expirywatch.core.navigation.EditorNavKey
import io.github.abhik9.expirywatch.core.navigation.ItemsNavKey
import io.github.abhik9.expirywatch.core.navigation.Navigator
import io.github.abhik9.expirywatch.core.notifications.ItemReminderAction
import io.github.abhik9.expirywatch.feature.editor.navigation.editorEntry
import io.github.abhik9.expirywatch.feature.insights.navigation.insightsEntry
import io.github.abhik9.expirywatch.feature.items.navigation.itemsEntry
import io.github.abhik9.expirywatch.feature.settings.navigation.settingsEntries
import io.github.abhik9.expirywatch.feature.shopping.navigation.shoppingEntries
import io.github.abhik9.expirywatch.navigation.TopLevelDestination
import kotlinx.coroutines.flow.Flow

/**
 * The app shell: an adaptive navigation bar (or rail on wide screens) around the screen on top
 * of the back stack. The bar is hidden on detail screens such as the editor.
 */
@Composable
fun ExpiryWatchApp(
    remindersEnabled: Boolean,
    observeReminderItem: (Long) -> Flow<Item?>,
    onReminderAction: (Long, ItemReminderAction) -> Unit,
    pendingDeepLink: DeepLink?,
    onDeepLinkHandled: () -> Unit,
) {
    val backStack = rememberNavBackStack(ItemsNavKey())
    val navigator = remember(backStack) { Navigator(backStack) }

    // The item actions sheet sits over inventory. Save its ID so recreation can reopen the sheet
    // and observe the current item even after the activity has consumed the notification intent.
    var reminderItemId by rememberSaveable { mutableStateOf<Long?>(null) }
    LaunchedEffect(pendingDeepLink) {
        pendingDeepLink?.let {
            reminderItemId = (it as? DeepLink.ItemActions)?.itemId
            navigator.handleDeepLink(it)
            onDeepLinkHandled()
        }
    }
    reminderItemId?.let { id ->
        key(id) {
            ReminderItemSheet(
                items = remember(id) { observeReminderItem(id) },
                onAction = { action ->
                    reminderItemId = null
                    onReminderAction(id, action)
                },
                onEdit = {
                    reminderItemId = null
                    navigator.navigate(EditorNavKey(itemId = id))
                },
                onDismiss = { reminderItemId = null },
            )
        }
    }
    if (remindersEnabled) NotificationPermissionRequest()

    val currentKey = backStack.lastOrNull() ?: ItemsNavKey()
    val currentTopLevelKey = navigator.currentTopLevelKey
    val layoutType = if (Navigator.isTopLevel(currentKey)) {
        NavigationSuiteScaffoldDefaults.calculateFromAdaptiveInfo(currentWindowAdaptiveInfoV2())
    } else {
        NavigationSuiteType.None
    }

    NavigationSuiteScaffold(
        navigationSuiteItems = {
            TopLevelDestination.entries.forEach { destination ->
                val selected = destination.matches(currentTopLevelKey)
                item(
                    selected = selected,
                    onClick = { navigator.navigate(destination.key) },
                    icon = {
                        Icon(
                            imageVector = if (selected) destination.selectedIcon else destination.unselectedIcon,
                            contentDescription = null,
                        )
                    },
                    label = { Text(stringResource(destination.label)) },
                )
            }
        },
        layoutType = layoutType,
    ) {
        NavDisplay(
            backStack = backStack,
            onBack = { navigator.goBack() },
            // Each back-stack entry owns its saved Compose state and its ViewModel. Two editor
            // entries can therefore hold different drafts even though they use the same composable.
            entryDecorators = listOf(
                rememberSaveableStateHolderNavEntryDecorator(),
                rememberViewModelStoreNavEntryDecorator(),
            ),
            entryProvider = entryProvider {
                itemsEntry(navigator)
                editorEntry(navigator)
                shoppingEntries(navigator)
                insightsEntry()
                settingsEntries(navigator)
            },
        )
    }
}

/**
 * Reminders are on by default, so on Android 13+ ask once per launch for permission to post
 * them. The system stops showing the prompt after the user declines twice.
 */
@Composable
private fun NotificationPermissionRequest() {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
    val context = LocalContext.current
    var asked by rememberSaveable { mutableStateOf(false) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    LaunchedEffect(Unit) {
        val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
        if (!granted && !asked) {
            asked = true
            launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }
}
