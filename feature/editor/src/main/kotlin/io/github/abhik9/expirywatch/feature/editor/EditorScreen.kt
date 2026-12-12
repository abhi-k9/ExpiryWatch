package io.github.abhik9.expirywatch.feature.editor

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.AddShoppingCart
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.QrCodeScanner
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.abhik9.expirywatch.core.designsystem.component.SectionHeader
import io.github.abhik9.expirywatch.core.domain.usecase.LabelsByUse
import io.github.abhik9.expirywatch.core.model.ItemStatus
import io.github.abhik9.expirywatch.core.model.QuantityUnit
import io.github.abhik9.expirywatch.core.scanner.BarcodeScannerDialog
import io.github.abhik9.expirywatch.core.ui.DateField
import io.github.abhik9.expirywatch.core.ui.LabelDialog
import io.github.abhik9.expirywatch.core.ui.LabelEmojis
import io.github.abhik9.expirywatch.core.ui.PickerField
import io.github.abhik9.expirywatch.core.ui.label
import io.github.abhik9.expirywatch.core.ui.rememberFocusRestorer
import io.github.abhik9.expirywatch.core.ui.restoreFocus
import java.time.LocalDate
import kotlinx.coroutines.flow.collectLatest

@Composable
internal fun EditorRoute(
    openScanner: Boolean,
    onDone: () -> Unit,
    viewModel: EditorViewModel,
) {
    val labels by viewModel.labels.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    var resetKey by remember { mutableIntStateOf(0) }
    // Updated on configuration changes without restarting the effect, which would drop a shown snackbar.
    val resources by rememberUpdatedState(LocalResources.current)

    LaunchedEffect(viewModel) {
        // Showing a snackbar suspends until it disappears. A later save or close must take
        // effect immediately, even if the previous confirmation is still on screen.
        viewModel.events.collectLatest { event ->
            when (event) {
                EditorEvent.Done -> onDone()

                EditorEvent.Conflict -> snackbarHostState.showSnackbar(
                    message = resources.getString(R.string.feature_editor_conflict),
                    withDismissAction = true,
                )

                is EditorEvent.ReadyForNextItem -> {
                    resetKey++
                    snackbarHostState.showSnackbar(
                        resources.getString(R.string.feature_editor_saved_item, event.savedName),
                    )
                }

                is EditorEvent.PutOnShoppingList -> snackbarHostState.showSnackbar(
                    message = resources.getString(
                        R.string.feature_editor_added_to_list,
                        event.added.names.first(),
                        event.added.list.name,
                    ),
                    withDismissAction = true,
                )
            }
        }
    }

    EditorScreen(
        isNewItem = viewModel.isNewItem,
        isLoading = viewModel.isLoading,
        isSaving = viewModel.isSaving,
        form = viewModel.form,
        errors = viewModel.errors,
        invalidAdditionalQuantities = viewModel.invalidAdditionalQuantities,
        lookup = viewModel.lookup,
        labels = labels,
        today = viewModel.today,
        hasUnsavedChanges = viewModel.hasUnsavedChanges,
        openScannerInitially = openScanner,
        onFormChange = viewModel::updateForm,
        onBarcodeScanned = viewModel::onBarcodeScanned,
        onLookUpBarcode = viewModel::lookUpBarcode,
        onSave = viewModel::save,
        onSaveAndAddAnother = viewModel::saveAndAddAnother,
        resetKey = resetKey,
        onFinish = viewModel::finish,
        onAddToShoppingList = viewModel::addToShoppingList,
        onDelete = viewModel::delete,
        onAddCategory = viewModel::addCategory,
        onAddLocation = viewModel::addLocation,
        onAddGroup = viewModel::addGroup,
        onClose = onDone,
        snackbarHostState = snackbarHostState,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun EditorScreen(
    isNewItem: Boolean,
    isLoading: Boolean,
    isSaving: Boolean,
    form: EditorForm,
    errors: Set<EditorError>,
    invalidAdditionalQuantities: Set<Int>,
    lookup: LookupState,
    labels: LabelsByUse,
    today: LocalDate,
    hasUnsavedChanges: Boolean,
    openScannerInitially: Boolean,
    onFormChange: ((EditorForm) -> EditorForm) -> Unit,
    onBarcodeScanned: (String) -> Unit,
    onLookUpBarcode: () -> Unit,
    onSave: () -> Unit,
    onSaveAndAddAnother: () -> Unit,
    onFinish: (ItemStatus) -> Unit,
    onAddToShoppingList: () -> Unit,
    onDelete: () -> Unit,
    onAddCategory: (name: String, emoji: String) -> Unit,
    onAddLocation: (name: String, emoji: String) -> Unit,
    onAddGroup: (name: String, emoji: String) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    resetKey: Int = 0,
    snackbarHostState: SnackbarHostState = remember { SnackbarHostState() },
) {
    var showScanner by rememberSaveable { mutableStateOf(openScannerInitially) }
    var showDiscardDialog by rememberSaveable { mutableStateOf(false) }
    var showDeleteDialog by rememberSaveable { mutableStateOf(false) }
    var newLabel by rememberSaveable { mutableStateOf<NewLabel?>(null) }
    val barcodeFocusRequester = remember { FocusRequester() }
    val scrollState = rememberScrollState()
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    // Save and add another reuses this destination. Reset focus and scroll for the next item
    // only after a successful save, so validation errors leave the current draft in view.
    LaunchedEffect(resetKey) {
        if (resetKey > 0) {
            focusManager.clearFocus()
            keyboard?.hide()
            scrollState.scrollTo(0)
        }
    }

    // Both Save actions validate synchronously. Reveal the first error in visual order once per
    // attempt. Revalidating as the user types must never scroll them away from the current field.
    var saveAttempt by remember { mutableIntStateOf(0) }
    fun submit(save: () -> Unit) {
        saveAttempt++
        save()
    }

    val targets = remember { EditorError.entries.associateWith { BringIntoViewRequester() } }
    val extraQuantity = remember { BringIntoViewRequester() }
    LaunchedEffect(saveAttempt) {
        if (saveAttempt == 0) return@LaunchedEffect
        val target = when {
            EditorError.NAME_REQUIRED in errors -> targets[EditorError.NAME_REQUIRED]
            EditorError.EXPIRY_REQUIRED in errors -> targets[EditorError.EXPIRY_REQUIRED]
            EditorError.OPENED_WINDOW_INVALID in errors -> targets[EditorError.OPENED_WINDOW_INVALID]
            invalidAdditionalQuantities.isNotEmpty() -> extraQuantity
            EditorError.QUANTITY_INVALID in errors -> targets[EditorError.QUANTITY_INVALID]
            EditorError.PRICE_INVALID in errors -> targets[EditorError.PRICE_INVALID]
            EditorError.REMIND_DAYS_INVALID in errors -> targets[EditorError.REMIND_DAYS_INVALID]
            else -> null
        }
        target?.bringIntoView()
    }

    val requestClose: () -> Unit = { if (hasUnsavedChanges) showDiscardDialog = true else onClose() }
    BackHandler(enabled = hasUnsavedChanges) { showDiscardDialog = true }

    Scaffold(
        modifier = modifier.imePadding(),
        snackbarHost = { SnackbarHost(snackbarHostState) },
        bottomBar = {
            if (!isLoading) {
                Surface(tonalElevation = 3.dp) {
                    FlowRow(
                        modifier = Modifier.fillMaxWidth().navigationBarsPadding().padding(
                            horizontal = 16.dp,
                            vertical = 8.dp,
                        ),
                        horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.End),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (isNewItem) {
                            OutlinedButton(onClick = { submit(onSaveAndAddAnother) }, enabled = !isSaving) {
                                Text(stringResource(R.string.feature_editor_save_add_another))
                            }
                        }
                        Button(onClick = { submit(onSave) }, enabled = !isSaving) {
                            Text(stringResource(R.string.feature_editor_save))
                        }
                    }
                }
            }
        },
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        stringResource(
                            if (isNewItem) R.string.feature_editor_title_add else R.string.feature_editor_title_edit,
                        ),
                    )
                },
                navigationIcon = {
                    IconButton(onClick = requestClose) {
                        Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.feature_editor_close))
                    }
                },
            )
        },
    ) { innerPadding ->
        if (isLoading) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                CircularProgressIndicator()
            }
            return@Scaffold
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(scrollState)
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            ProductSection(
                form = form,
                lookup = lookup,
                barcodeFocusRequester = barcodeFocusRequester,
                onFormChange = onFormChange,
                onScanClick = { showScanner = true },
                onLookUpBarcode = onLookUpBarcode,
            )

            val nameFocus = rememberFocusRestorer()
            OutlinedTextField(
                value = form.name,
                onValueChange = { name -> onFormChange { it.copy(name = name) } },
                modifier = Modifier
                    .fillMaxWidth()
                    .bringIntoViewRequester(targets.getValue(EditorError.NAME_REQUIRED))
                    .restoreFocus(nameFocus),
                label = { Text(stringResource(R.string.feature_editor_name)) },
                isError = EditorError.NAME_REQUIRED in errors,
                supportingText = if (EditorError.NAME_REQUIRED in errors) {
                    { Text(stringResource(R.string.feature_editor_error_name)) }
                } else {
                    null
                },
                singleLine = true,
                keyboardOptions = KeyboardOptions(
                    capitalization = KeyboardCapitalization.Sentences,
                    imeAction = ImeAction.Next,
                ),
            )
            OutlinedTextField(
                value = form.brand,
                onValueChange = { brand -> onFormChange { it.copy(brand = brand) } },
                modifier = Modifier.fillMaxWidth(),
                label = { Text(stringResource(R.string.feature_editor_brand)) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(
                    capitalization = KeyboardCapitalization.Words,
                    imeAction = ImeAction.Next,
                ),
            )

            SectionHeader(stringResource(R.string.feature_editor_section_expiry), Modifier.padding(top = 8.dp))
            DateField(
                label = stringResource(R.string.feature_editor_expiry_date),
                date = form.expiryDate,
                onDateChange = { date -> onFormChange { it.copy(expiryDate = date) } },
                modifier = Modifier.bringIntoViewRequester(targets.getValue(EditorError.EXPIRY_REQUIRED)),
                isError = EditorError.EXPIRY_REQUIRED in errors,
                errorText = stringResource(R.string.feature_editor_error_expiry),
            )
            ExpiryQuickPicks(today = today, onPick = { date -> onFormChange { it.copy(expiryDate = date) } })

            OpenedSection(
                form = form,
                errors = errors,
                today = today,
                onFormChange = onFormChange,
                windowRequester = targets.getValue(EditorError.OPENED_WINDOW_INVALID),
            )

            AdditionalDates(
                dates = form.additionalDates,
                invalidQuantities = invalidAdditionalQuantities,
                firstInvalidRequester = extraQuantity,
                suggestedDate = form.latestExpiryDate,
                onAdd = { date -> onFormChange { it.withAdditionalDate(date) } },
                onChange = { key, transform -> onFormChange { it.updateAdditionalDate(key, transform) } },
                onRemove = { key -> onFormChange { it.withoutAdditionalDate(key) } },
            )

            SectionHeader(stringResource(R.string.feature_editor_section_details), Modifier.padding(top = 8.dp))
            val selectedCategory = labels.categories.firstOrNull { it.id == form.categoryId }
            val selectedLocation = labels.locations.firstOrNull { it.id == form.locationId }
            val selectedGroup = labels.groups.firstOrNull { it.id == form.groupId }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                PickerField(
                    label = stringResource(R.string.feature_editor_category),
                    selectedText = selectedCategory?.let { "${it.emoji} ${it.name}" },
                    noneText = stringResource(R.string.feature_editor_none),
                    options = remember(labels.categories) {
                        labels.categories.sortedBy { it.name.lowercase() }.map { it.id to "${it.emoji} ${it.name}" }
                    },
                    onSelect = { id -> onFormChange { it.copy(categoryId = id) } },
                    modifier = Modifier.weight(1f),
                    addText = stringResource(R.string.feature_editor_new_category),
                    onAdd = { newLabel = NewLabel.CATEGORY },
                )
                PickerField(
                    label = stringResource(R.string.feature_editor_location),
                    selectedText = selectedLocation?.let { "${it.emoji} ${it.name}" },
                    noneText = stringResource(R.string.feature_editor_none),
                    options = remember(labels.locations) {
                        labels.locations.sortedBy { it.name.lowercase() }.map { it.id to "${it.emoji} ${it.name}" }
                    },
                    onSelect = { id -> onFormChange { it.copy(locationId = id) } },
                    modifier = Modifier.weight(1f),
                    addText = stringResource(R.string.feature_editor_new_location),
                    onAdd = { newLabel = NewLabel.LOCATION },
                )
            }
            if (labels.recentCategories.isNotEmpty()) {
                Text(
                    stringResource(R.string.feature_editor_recent_categories),
                    style = MaterialTheme.typography.labelMedium,
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    labels.recentCategories.forEach { category ->
                        FilterChip(
                            selected = category.id == form.categoryId,
                            onClick = { onFormChange { it.copy(categoryId = category.id) } },
                            label = { Text("${category.emoji} ${category.name}") },
                        )
                    }
                }
            }
            PickerField(
                label = stringResource(R.string.feature_editor_group),
                selectedText = selectedGroup?.let { "${it.emoji} ${it.name}" },
                noneText = stringResource(R.string.feature_editor_no_group),
                options = remember(labels.groups) {
                    labels.groups.sortedBy { it.name.lowercase() }.map { it.id to "${it.emoji} ${it.name}" }
                },
                onSelect = { id -> onFormChange { it.copy(groupId = id) } },
                modifier = Modifier.fillMaxWidth(),
                addText = stringResource(R.string.feature_editor_new_group),
                onAdd = { newLabel = NewLabel.GROUP },
            )
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = form.quantityText,
                    onValueChange = { text -> onFormChange { it.copy(quantityText = text) } },
                    modifier = Modifier
                        .weight(1f)
                        .bringIntoViewRequester(targets.getValue(EditorError.QUANTITY_INVALID)),
                    label = { Text(stringResource(R.string.feature_editor_quantity)) },
                    isError = EditorError.QUANTITY_INVALID in errors,
                    supportingText = if (EditorError.QUANTITY_INVALID in errors) {
                        { Text(stringResource(R.string.feature_editor_error_quantity)) }
                    } else {
                        null
                    },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Next),
                )
                val unitLabels = QuantityUnit.entries.associateWith { it.label() }
                PickerField(
                    label = stringResource(R.string.feature_editor_unit),
                    selectedText = unitLabels.getValue(form.unit),
                    noneText = null,
                    options = QuantityUnit.entries.map { it.ordinal.toLong() to unitLabels.getValue(it) },
                    onSelect = { ordinal ->
                        val unit = QuantityUnit.entries[(ordinal ?: 0L).toInt()]
                        onFormChange { it.copy(unit = unit) }
                    },
                    modifier = Modifier.weight(1f),
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = form.priceText,
                    onValueChange = { text -> onFormChange { it.copy(priceText = text) } },
                    modifier = Modifier
                        .weight(1f)
                        .bringIntoViewRequester(targets.getValue(EditorError.PRICE_INVALID)),
                    label = { Text(stringResource(R.string.feature_editor_price)) },
                    isError = EditorError.PRICE_INVALID in errors,
                    supportingText = {
                        Text(
                            stringResource(
                                if (EditorError.PRICE_INVALID in errors) {
                                    R.string.feature_editor_error_price
                                } else {
                                    R.string.feature_editor_price_hint
                                },
                            ),
                        )
                    },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                )
                OutlinedTextField(
                    value = form.remindDaysText,
                    onValueChange = { text -> onFormChange { it.copy(remindDaysText = text.filter(Char::isDigit)) } },
                    modifier = Modifier
                        .weight(1f)
                        .bringIntoViewRequester(targets.getValue(EditorError.REMIND_DAYS_INVALID)),
                    label = { Text(stringResource(R.string.feature_editor_remind_days)) },
                    isError = EditorError.REMIND_DAYS_INVALID in errors,
                    supportingText = {
                        Text(
                            stringResource(
                                if (EditorError.REMIND_DAYS_INVALID in errors) {
                                    R.string.feature_editor_error_remind_days
                                } else {
                                    R.string.feature_editor_remind_days_hint
                                },
                            ),
                        )
                    },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                )
            }
            OutlinedTextField(
                value = form.notes,
                onValueChange = { notes -> onFormChange { it.copy(notes = notes) } },
                modifier = Modifier.fillMaxWidth(),
                label = { Text(stringResource(R.string.feature_editor_notes)) },
                minLines = 2,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
            )

            if (!isNewItem) {
                HorizontalDivider(Modifier.padding(vertical = 8.dp))
                ExistingItemActions(
                    onFinish = onFinish,
                    onAddToShoppingList = onAddToShoppingList,
                    onDeleteClick = { showDeleteDialog = true },
                )
            }
        }
    }

    newLabel?.let { kind ->
        val close = { newLabel = null }
        LabelDialog(
            title = stringResource(
                when (kind) {
                    NewLabel.CATEGORY -> R.string.feature_editor_new_category_title
                    NewLabel.LOCATION -> R.string.feature_editor_new_location_title
                    NewLabel.GROUP -> R.string.feature_editor_new_group_title
                },
            ),
            confirmText = stringResource(R.string.feature_editor_create),
            suggestions = when (kind) {
                NewLabel.CATEGORY -> LabelEmojis.CATEGORIES
                NewLabel.LOCATION -> LabelEmojis.LOCATIONS
                NewLabel.GROUP -> LabelEmojis.GROUPS
            },
            onConfirm = { name, emoji ->
                close()
                when (kind) {
                    NewLabel.CATEGORY -> onAddCategory(name, emoji)
                    NewLabel.LOCATION -> onAddLocation(name, emoji)
                    NewLabel.GROUP -> onAddGroup(name, emoji)
                }
            },
            onDismiss = close,
        )
    }

    if (showScanner) {
        BarcodeScannerDialog(
            onBarcodeScanned = { barcode ->
                showScanner = false
                onBarcodeScanned(barcode)
            },
            onEnterManually = {
                showScanner = false
                barcodeFocusRequester.requestFocus()
            },
            onDismiss = { showScanner = false },
        )
    }
    if (showDiscardDialog) {
        ConfirmDialog(
            title = stringResource(R.string.feature_editor_discard_title),
            text = stringResource(R.string.feature_editor_discard_message),
            confirmText = stringResource(R.string.feature_editor_discard),
            onConfirm = {
                showDiscardDialog = false
                onClose()
            },
            onDismiss = { showDiscardDialog = false },
        )
    }
    if (showDeleteDialog) {
        ConfirmDialog(
            title = stringResource(R.string.feature_editor_delete_title),
            text = stringResource(R.string.feature_editor_delete_message),
            confirmText = stringResource(R.string.feature_editor_delete),
            onConfirm = {
                showDeleteDialog = false
                onDelete()
            },
            onDismiss = { showDeleteDialog = false },
        )
    }
}

@Composable
private fun OpenedSection(
    form: EditorForm,
    errors: Set<EditorError>,
    today: LocalDate,
    onFormChange: ((EditorForm) -> EditorForm) -> Unit,
    windowRequester: BringIntoViewRequester,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(stringResource(R.string.feature_editor_opened), style = MaterialTheme.typography.bodyLarge)
            Text(
                stringResource(R.string.feature_editor_opened_description),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(
            checked = form.isOpened,
            onCheckedChange = { opened ->
                onFormChange { it.copy(isOpened = opened, openedDate = if (opened) it.openedDate ?: today else null) }
            },
        )
    }
    if (form.isOpened) {
        DateField(
            label = stringResource(R.string.feature_editor_opened_date),
            date = form.openedDate,
            onDateChange = { date -> onFormChange { it.copy(openedDate = date) } },
            latestSelectableDate = today,
        )
    }
    OutlinedTextField(
        value = form.useWithinDaysText,
        onValueChange = { text -> onFormChange { it.copy(useWithinDaysText = text.filter(Char::isDigit)) } },
        modifier = Modifier.fillMaxWidth().bringIntoViewRequester(windowRequester),
        label = { Text(stringResource(R.string.feature_editor_use_within_days)) },
        isError = EditorError.OPENED_WINDOW_INVALID in errors,
        supportingText = {
            Text(
                stringResource(
                    if (EditorError.OPENED_WINDOW_INVALID in errors) {
                        R.string.feature_editor_error_use_within
                    } else {
                        R.string.feature_editor_use_within_days_help
                    },
                ),
            )
        },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Next),
    )
}

@Composable
private fun ExistingItemActions(
    onFinish: (ItemStatus) -> Unit,
    onAddToShoppingList: () -> Unit,
    onDeleteClick: () -> Unit,
) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilledTonalButton(onClick = { onFinish(ItemStatus.CONSUMED) }, modifier = Modifier.weight(1f)) {
            Icon(Icons.Outlined.CheckCircle, contentDescription = null, modifier = Modifier.size(18.dp))
            Text(stringResource(R.string.feature_editor_mark_consumed), modifier = Modifier.padding(start = 8.dp))
        }
        OutlinedButton(onClick = { onFinish(ItemStatus.WASTED) }, modifier = Modifier.weight(1f)) {
            Text(stringResource(R.string.feature_editor_mark_wasted))
        }
    }
    OutlinedButton(onClick = onAddToShoppingList, modifier = Modifier.fillMaxWidth()) {
        Icon(Icons.Outlined.AddShoppingCart, contentDescription = null, modifier = Modifier.size(18.dp))
        Text(stringResource(R.string.feature_editor_add_to_shopping_list), modifier = Modifier.padding(start = 8.dp))
    }
    TextButton(
        onClick = onDeleteClick,
        colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
    ) {
        Icon(Icons.Outlined.Delete, contentDescription = null, modifier = Modifier.size(18.dp))
        Text(stringResource(R.string.feature_editor_delete), modifier = Modifier.padding(start = 8.dp))
    }
}

@Composable
private fun ConfirmDialog(
    title: String,
    text: String,
    confirmText: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(text) },
        confirmButton = { TextButton(onClick = onConfirm) { Text(confirmText) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.feature_editor_cancel)) } },
    )
}

@Composable
internal fun BarcodeField(
    barcode: String,
    onBarcodeChange: (String) -> Unit,
    onScanClick: () -> Unit,
    onLookUp: () -> Unit,
    focusRequester: FocusRequester,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        OutlinedTextField(
            value = barcode,
            onValueChange = onBarcodeChange,
            modifier = Modifier
                .weight(1f)
                .focusRequester(focusRequester),
            label = { Text(stringResource(R.string.feature_editor_barcode)) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { onLookUp() }),
            trailingIcon = {
                if (barcode.isNotBlank()) {
                    IconButton(onClick = onLookUp) {
                        Icon(
                            Icons.Outlined.Search,
                            contentDescription = stringResource(R.string.feature_editor_look_up),
                        )
                    }
                }
            },
        )
        FilledTonalButton(onClick = onScanClick) {
            Icon(Icons.Outlined.QrCodeScanner, contentDescription = null, modifier = Modifier.size(18.dp))
            Text(stringResource(R.string.feature_editor_scan), modifier = Modifier.padding(start = 8.dp))
        }
    }
}

/** What the dialog for making a label while editing an item makes. */
private enum class NewLabel { CATEGORY, LOCATION, GROUP }
