package io.github.abhik9.expirywatch.feature.editor

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.abhik9.expirywatch.core.domain.repository.CategoryRepository
import io.github.abhik9.expirywatch.core.domain.repository.CustomGroupRepository
import io.github.abhik9.expirywatch.core.domain.repository.ItemRepository
import io.github.abhik9.expirywatch.core.domain.repository.StorageLocationRepository
import io.github.abhik9.expirywatch.core.domain.shopping.AddItemsToShoppingListUseCase
import io.github.abhik9.expirywatch.core.domain.shopping.AddedToShoppingList
import io.github.abhik9.expirywatch.core.domain.usecase.AdditionalDate
import io.github.abhik9.expirywatch.core.domain.usecase.DeleteItemUseCase
import io.github.abhik9.expirywatch.core.domain.usecase.FinishItemUseCase
import io.github.abhik9.expirywatch.core.domain.usecase.ItemValidationError
import io.github.abhik9.expirywatch.core.domain.usecase.ItemValidator
import io.github.abhik9.expirywatch.core.domain.usecase.LabelsByUse
import io.github.abhik9.expirywatch.core.domain.usecase.LookupProductUseCase
import io.github.abhik9.expirywatch.core.domain.usecase.ObserveLabelsByUseUseCase
import io.github.abhik9.expirywatch.core.domain.usecase.ProductLookupResult
import io.github.abhik9.expirywatch.core.domain.usecase.SaveItemResult
import io.github.abhik9.expirywatch.core.domain.usecase.SaveItemUseCase
import io.github.abhik9.expirywatch.core.model.Category
import io.github.abhik9.expirywatch.core.model.CustomGroup
import io.github.abhik9.expirywatch.core.model.Item
import io.github.abhik9.expirywatch.core.model.ItemStatus
import io.github.abhik9.expirywatch.core.model.ProductInfo
import io.github.abhik9.expirywatch.core.model.ProductSource
import io.github.abhik9.expirywatch.core.model.QuantityUnit
import io.github.abhik9.expirywatch.core.model.StorageLocation
import io.github.abhik9.expirywatch.core.navigation.EditorNavKey
import io.github.abhik9.expirywatch.core.ui.parseQuantity
import io.github.abhik9.expirywatch.core.ui.toQuantityText
import java.io.IOException
import java.time.Clock
import java.time.LocalDate
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** The editable fields, kept as entered (e.g. quantity as text) until the item is saved. */
data class EditorForm(
    val name: String = "",
    val brand: String = "",
    val barcode: String = "",
    val categoryId: Long? = null,
    val locationId: Long? = null,
    val groupId: Long? = null,
    val quantityText: String = "1",
    val unit: QuantityUnit = QuantityUnit.PIECES,
    val expiryDate: LocalDate? = null,
    val isOpened: Boolean = false,
    val openedDate: LocalDate? = null,
    val useWithinDaysText: String = "",
    /** Days before expiry the item counts as expiring soon; empty to follow the setting. */
    val remindDaysText: String = "",
    val priceText: String = "",
    val notes: String = "",
    val imageUrl: String? = null,
    val additionalDates: List<AdditionalDateForm> = emptyList(),
)

/** More of the same product that expires on another day, saved as an item of its own. */
data class AdditionalDateForm(
    /** Tells the rows apart while they're edited. */
    val key: Int,
    val expiryDate: LocalDate,
    val quantityText: String = "1",
)

/** The latest of the expiry dates entered so far, where the next one most likely is. */
internal val EditorForm.latestExpiryDate: LocalDate?
    get() = (listOfNotNull(expiryDate) + additionalDates.map { it.expiryDate }).maxOrNull()

internal fun EditorForm.withAdditionalDate(date: LocalDate): EditorForm {
    val key = (additionalDates.maxOfOrNull { it.key } ?: 0) + 1
    return copy(additionalDates = additionalDates + AdditionalDateForm(key, date))
}

internal fun EditorForm.updateAdditionalDate(
    key: Int,
    transform: (AdditionalDateForm) -> AdditionalDateForm,
): EditorForm = copy(additionalDates = additionalDates.map { if (it.key == key) transform(it) else it })

internal fun EditorForm.withoutAdditionalDate(key: Int): EditorForm =
    copy(additionalDates = additionalDates.filterNot { it.key == key })

enum class EditorError {
    NAME_REQUIRED,
    EXPIRY_REQUIRED,
    QUANTITY_INVALID,
    OPENED_WINDOW_INVALID,
    REMIND_DAYS_INVALID,
    PRICE_INVALID,
}

sealed interface LookupState {
    data object Idle : LookupState

    data object Loading : LookupState

    data class Found(val source: ProductSource) : LookupState

    data object NotFound : LookupState

    data object Unavailable : LookupState

    data object NotFoundOnlineLookupOff : LookupState
}

sealed interface EditorEvent {
    /** The item was saved, deleted or finished: the editor should close. */
    data object Done : EditorEvent

    /** Keep the draft available to copy when another action changed the stored item. */
    data object Conflict : EditorEvent

    data object SaveFailed : EditorEvent

    /** A new item was saved and the form is ready for another one. */
    data class ReadyForNextItem(val savedName: String) : EditorEvent

    /** The item's product was put on a shopping list. */
    data class PutOnShoppingList(val added: AddedToShoppingList) : EditorEvent
}

/**
 * Keeps a draft for one editor entry. An existing item seeds the form once so a later database
 * emission cannot overwrite typing. [initialForm] is the baseline for the discard prompt, and
 * [existingItem] supplies stored fields that the form does not edit when building the item to save.
 */
@HiltViewModel(assistedFactory = EditorViewModel.Factory::class)
class EditorViewModel @AssistedInject constructor(
    @Assisted private val key: EditorNavKey,
    private val categoryRepository: CategoryRepository,
    private val locationRepository: StorageLocationRepository,
    private val groupRepository: CustomGroupRepository,
    observeLabelsByUse: ObserveLabelsByUseUseCase,
    private val itemRepository: ItemRepository,
    private val saveItem: SaveItemUseCase,
    private val finishItem: FinishItemUseCase,
    private val deleteItem: DeleteItemUseCase,
    private val lookupProduct: LookupProductUseCase,
    private val addItemsToShoppingList: AddItemsToShoppingListUseCase,
    private val clock: Clock,
) : ViewModel() {
    // Form state is Compose state, so text fields update synchronously as the user types.
    var form by mutableStateOf(EditorForm())
        private set
    var errors by mutableStateOf(emptySet<EditorError>())
        private set

    /** Keys of the additional dates whose quantity isn't valid. */
    var invalidAdditionalQuantities by mutableStateOf(emptySet<Int>())
        private set
    var lookup by mutableStateOf<LookupState>(LookupState.Idle)
        private set
    var isLoading by mutableStateOf(key.itemId != null)
        private set
    var isSaving by mutableStateOf(false)
        private set

    val isNewItem: Boolean = key.itemId == null
    val today: LocalDate get() = LocalDate.now(clock)

    val hasUnsavedChanges: Boolean get() = !isLoading && form != initialForm

    /** The categories, locations and groups to pick from, the ones used most and lately first. */
    val labels: StateFlow<LabelsByUse> = observeLabelsByUse()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), LabelsByUse())

    private val _events = Channel<EditorEvent>(Channel.BUFFERED)
    val events: Flow<EditorEvent> = _events.receiveAsFlow()

    private var existingItem: Item? = null
    private var initialForm = EditorForm()
    private var lookupJob: Job? = null

    init {
        key.itemId?.let { id ->
            viewModelScope.launch {
                val item = itemRepository.observeItem(id).first()
                if (item == null) {
                    // Deleted elsewhere, e.g. from another screen or a backup restore.
                    _events.send(EditorEvent.Done)
                    return@launch
                }
                existingItem = item
                form = item.toForm()
                initialForm = form
                isLoading = false
            }
        }
    }

    fun updateForm(transform: (EditorForm) -> EditorForm) {
        val changed = transform(form)
        if (changed.barcode.trim() != form.barcode.trim()) {
            // Typing a different code also invalidates the previous lookup's status message.
            lookupJob?.cancel()
            lookup = LookupState.Idle
        }
        form = changed
        if (errors.isNotEmpty() || invalidAdditionalQuantities.isNotEmpty()) revalidate()
    }

    fun onBarcodeScanned(barcode: String) {
        updateForm { it.copy(barcode = barcode) }
        lookUpBarcode()
    }

    /** Fills in empty fields with what's known about the barcode's product. */
    fun lookUpBarcode() {
        val barcode = form.barcode.trim()
        if (barcode.isEmpty()) return
        lookupJob?.cancel()
        lookup = LookupState.Loading
        lookupJob = viewModelScope.launch {
            val result = lookupProduct(barcode)
            // Some catalogs can finish a blocking request even after the job was cancelled.
            ensureActive()
            lookup = when (result) {
                is ProductLookupResult.Found -> {
                    updateForm { it.withProduct(result.product) }
                    LookupState.Found(result.product.source)
                }

                ProductLookupResult.NotFound -> LookupState.NotFound

                ProductLookupResult.CatalogUnavailable -> LookupState.Unavailable

                ProductLookupResult.NotFoundOnlineLookupOff -> LookupState.NotFoundOnlineLookupOff
            }
        }
    }

    fun save() = save(addAnother = false)

    fun saveAndAddAnother() {
        if (isNewItem) save(addAnother = true)
    }

    private fun save(addAnother: Boolean) {
        if (!revalidate() || isSaving) return
        val expiryDate = form.expiryDate ?: return

        isSaving = true
        val submitted = form
        viewModelScope.launch {
            try {
                persist(submitted, expiryDate, addAnother)
            } catch (_: IOException) {
                // The repository rolled back every package and its barcode. Keep the draft for retry.
                _events.send(EditorEvent.SaveFailed)
            } finally {
                isSaving = false
            }
        }
    }

    private suspend fun persist(submitted: EditorForm, expiryDate: LocalDate, addAnother: Boolean) {
        val item = buildItem(submitted, expiryDate)
        val additionalDates = submitted.additionalDates.mapNotNull { row ->
            row.quantityText.parseQuantity()?.let { AdditionalDate(row.expiryDate, it) }
        }
        when (val result = saveItem(item, additionalDates, original = existingItem)) {
            is SaveItemResult.Saved -> {
                if (addAnother) {
                    // A lookup for the previous product must never fill the next item's form.
                    lookupJob?.cancel()
                    lookup = LookupState.Idle
                    form = EditorForm(categoryId = item.category?.id, locationId = item.location?.id)
                    initialForm = form
                    errors = emptySet()
                    invalidAdditionalQuantities = emptySet()
                    _events.send(EditorEvent.ReadyForNextItem(item.name))
                } else {
                    _events.send(EditorEvent.Done)
                }
            }

            SaveItemResult.Conflict -> _events.send(EditorEvent.Conflict)

            is SaveItemResult.Invalid -> errors = result.errors.map(::toEditorError).toSet()
        }
    }

    fun finish(outcome: ItemStatus) {
        val id = existingItem?.id ?: return
        viewModelScope.launch {
            finishItem(id, outcome)
            _events.send(EditorEvent.Done)
        }
    }

    /** Puts the item's product on the shopping list in use, as it was last saved. */
    fun addToShoppingList() {
        val item = existingItem ?: return
        viewModelScope.launch {
            val added = addItemsToShoppingList(listOf(item))
            if (added.names.isNotEmpty()) _events.send(EditorEvent.PutOnShoppingList(added))
        }
    }

    /** Makes a category and puts the item in it. */
    fun addCategory(name: String, emoji: String) = addLabel(name) { trimmed ->
        val id = categoryRepository.upsert(Category(name = trimmed, emoji = emoji.ifBlank { DEFAULT_EMOJI }))
        updateForm { it.copy(categoryId = id) }
    }

    /** Makes a storage location and keeps the item there. */
    fun addLocation(name: String, emoji: String) = addLabel(name) { trimmed ->
        val id = locationRepository.upsert(StorageLocation(name = trimmed, emoji = emoji.ifBlank { DEFAULT_EMOJI }))
        updateForm { it.copy(locationId = id) }
    }

    /** Makes a group and puts the item in it. */
    fun addGroup(name: String, emoji: String) = addLabel(name) { trimmed ->
        val id = groupRepository.upsert(CustomGroup(name = trimmed, emoji = emoji.ifBlank { DEFAULT_EMOJI }))
        updateForm { it.copy(groupId = id) }
    }

    private fun addLabel(name: String, create: suspend (String) -> Unit) {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return
        viewModelScope.launch { create(trimmed) }
    }

    fun delete() {
        val item = existingItem ?: return
        viewModelScope.launch {
            deleteItem(item)
            _events.send(EditorEvent.Done)
        }
    }

    // The UI's labels flow may be inactive. Read only the selected labels from their repositories
    // so an unlabelled item can be saved without starting three extra Room queries.
    private suspend fun buildItem(form: EditorForm, expiryDate: LocalDate): Item {
        val base = existingItem ?: Item(name = "", expiryDate = expiryDate)
        val category = form.categoryId?.let { id ->
            categoryRepository.observeCategories().first().find { it.id == id }
        }
        val location = form.locationId?.let { id ->
            locationRepository.observeLocations().first().find { it.id == id }
        }
        val group = form.groupId?.let { id ->
            groupRepository.observeGroups().first().find { it.id == id }
        }
        return base.copy(
            name = form.name,
            brand = form.brand,
            barcode = form.barcode,
            category = category,
            location = location,
            customGroup = group,
            quantity = form.quantityText.parseQuantity() ?: base.quantity,
            unit = form.unit,
            expiryDate = expiryDate,
            openedDate = if (form.isOpened) form.openedDate ?: today else null,
            useWithinDaysAfterOpening = form.useWithinDaysText.trim().toIntOrNull(),
            remindDaysBefore = form.remindDaysText.trim().toIntOrNull(),
            price = form.priceText.parseQuantity(),
            notes = form.notes,
            imageUrl = form.imageUrl,
        )
    }

    /** Checks the form and shows what's wrong with it. Returns whether it can be saved. */
    private fun revalidate(): Boolean {
        errors = validate(form)
        invalidAdditionalQuantities = form.additionalDates
            .filterNot { it.quantityText.isValidQuantity() }
            .mapTo(mutableSetOf()) { it.key }
        return errors.isEmpty() && invalidAdditionalQuantities.isEmpty()
    }

    private fun validate(form: EditorForm): Set<EditorError> = buildSet {
        if (form.name.isBlank()) add(EditorError.NAME_REQUIRED)
        if (form.expiryDate == null) add(EditorError.EXPIRY_REQUIRED)
        if (!form.quantityText.isValidQuantity()) add(EditorError.QUANTITY_INVALID)
        val window = form.useWithinDaysText.trim()
        if (window.isNotEmpty() && window.toIntOrNull() !in ItemValidator.OPENED_WINDOW_DAYS_RANGE) {
            add(EditorError.OPENED_WINDOW_INVALID)
        }
        val remindDays = form.remindDaysText.trim()
        if (remindDays.isNotEmpty() && remindDays.toIntOrNull() !in ItemValidator.REMIND_DAYS_BEFORE_RANGE) {
            add(EditorError.REMIND_DAYS_INVALID)
        }
        val price = form.priceText.trim()
        if (price.isNotEmpty() && price.parseQuantity()?.takeIf { it >= 0 && it <= ItemValidator.MAX_PRICE } == null) {
            add(EditorError.PRICE_INVALID)
        }
    }

    private fun toEditorError(error: ItemValidationError): EditorError = when (error) {
        ItemValidationError.NAME_REQUIRED -> EditorError.NAME_REQUIRED
        ItemValidationError.QUANTITY_INVALID -> EditorError.QUANTITY_INVALID
        ItemValidationError.OPENED_WINDOW_INVALID -> EditorError.OPENED_WINDOW_INVALID
        ItemValidationError.REMIND_DAYS_INVALID -> EditorError.REMIND_DAYS_INVALID
        ItemValidationError.PRICE_INVALID -> EditorError.PRICE_INVALID
    }

    @AssistedFactory
    interface Factory {
        fun create(key: EditorNavKey): EditorViewModel
    }

    private companion object {
        const val STOP_TIMEOUT_MILLIS = 5_000L
        const val DEFAULT_EMOJI = "📦"
    }
}

private fun String.isValidQuantity(): Boolean = parseQuantity()?.let(ItemValidator::isValidQuantity) == true

private fun Item.toForm() = EditorForm(
    name = name,
    brand = brand.orEmpty(),
    barcode = barcode.orEmpty(),
    categoryId = category?.id,
    locationId = location?.id,
    groupId = customGroup?.id,
    quantityText = quantity.toQuantityText(),
    unit = unit,
    expiryDate = expiryDate,
    isOpened = openedDate != null,
    openedDate = openedDate,
    useWithinDaysText = useWithinDaysAfterOpening?.toString().orEmpty(),
    remindDaysText = remindDaysBefore?.toString().orEmpty(),
    priceText = price?.toQuantityText().orEmpty(),
    notes = notes.orEmpty(),
    imageUrl = imageUrl,
)

/**
 * Fills in what the user hasn't entered yet. Anything they typed wins over the looked-up product,
 * and the quantity is only replaced while it's still the default.
 */
private fun EditorForm.withProduct(product: ProductInfo): EditorForm {
    val quantityIsDefault = quantityText == EditorForm().quantityText && unit == EditorForm().unit
    return copy(
        name = name.ifBlank { product.name },
        brand = brand.ifBlank { product.brand.orEmpty() },
        categoryId = categoryId ?: product.categoryId,
        locationId = locationId ?: product.locationId,
        quantityText = product.quantity?.takeIf { quantityIsDefault }?.toQuantityText() ?: quantityText,
        unit = product.unit?.takeIf { quantityIsDefault } ?: unit,
        useWithinDaysText = useWithinDaysText.ifBlank { product.useWithinDaysAfterOpening?.toString().orEmpty() },
        imageUrl = imageUrl ?: product.imageUrl,
    )
}
