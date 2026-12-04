package io.github.abhik9.expirywatch.core.notifications

import io.github.abhik9.expirywatch.core.common.diagnostics.EventLog
import io.github.abhik9.expirywatch.core.domain.repository.ItemRepository
import io.github.abhik9.expirywatch.core.domain.repository.UserSettingsRepository
import io.github.abhik9.expirywatch.core.domain.usecase.FinishItemUseCase
import io.github.abhik9.expirywatch.core.domain.usecase.GetExpirySummaryUseCase
import io.github.abhik9.expirywatch.core.domain.usecase.SnoozeLength
import io.github.abhik9.expirywatch.core.domain.usecase.SnoozeRemindersUseCase
import io.github.abhik9.expirywatch.core.model.ItemStatus
import java.time.Clock
import java.time.LocalDate
import javax.inject.Inject
import kotlinx.coroutines.flow.first

/** Single-item actions shared by the notification buttons and the in-app reminder sheet. */
enum class ItemReminderAction(internal val action: String) {
    USED_UP(ReminderActions.ACTION_USED_UP),
    THROWN_AWAY(ReminderActions.ACTION_THROWN_AWAY),
    SNOOZE(ReminderActions.ACTION_SNOOZE),
}

/** Updates inventory and quietly refreshes the notifications after a reminder action. */
class ReminderActions @Inject internal constructor(
    private val settingsRepository: UserSettingsRepository,
    private val getExpirySummary: GetExpirySummaryUseCase,
    private val itemRepository: ItemRepository,
    private val finishItem: FinishItemUseCase,
    private val snoozeReminders: SnoozeRemindersUseCase,
    private val notifier: ExpiryNotifier,
    private val clock: Clock,
    private val log: EventLog,
) {
    suspend operator fun invoke(itemId: Long, action: ItemReminderAction) = invoke(action.action, itemId)

    /** Runs the [action] the user picked, for the item with [itemId] unless it's [ACTION_SNOOZE_ALL]. */
    internal suspend operator fun invoke(action: String, itemId: Long?) {
        when (action) {
            ACTION_SNOOZE_ALL -> snoozeAll()
            ACTION_USED_UP -> itemId?.let { finish(it, ItemStatus.CONSUMED) }
            ACTION_THROWN_AWAY -> itemId?.let { finish(it, ItemStatus.WASTED) }
            ACTION_SNOOZE -> itemId?.let { snooze(it) }
            else -> return
        }
        notifier.updateExpiryReminder(currentSummary(), settings().snoozeAllIncludesExpiringSoon)
    }

    /** Snoozes what the reminder is about for a week: everything, or as the settings say, only what expired. */
    private suspend fun snoozeAll() {
        val items = currentSummary().toSnoozeAll(settings().snoozeAllIncludesExpiringSoon).map { it.item }
        snoozeReminders(items, snoozeEnd())
        log.record { "reminder action: snoozed ${items.size} items" }
    }

    private suspend fun finish(itemId: Long, outcome: ItemStatus) {
        finishItem(itemId, outcome)
        notifier.cancelItemReminder(itemId)
        log.record { "reminder action: item $itemId ${outcome.name.lowercase()}" }
    }

    private suspend fun snooze(itemId: Long) {
        itemRepository.observeItem(itemId).first()?.takeIf { it.status == ItemStatus.ACTIVE }
            ?.let { snoozeReminders(listOf(it), snoozeEnd()) }
        notifier.cancelItemReminder(itemId)
        log.record { "reminder action: item $itemId snoozed" }
    }

    private fun snoozeEnd(): LocalDate = SnoozeLength.ONE_WEEK.resumeDate(LocalDate.now(clock))

    private suspend fun settings() = settingsRepository.settings.first()

    private suspend fun currentSummary() = getExpirySummary().forReminder(settings().remindAboutExpired)

    internal companion object {
        const val ACTION_SNOOZE_ALL = "io.github.abhik9.expirywatch.action.SNOOZE_ALL"
        const val ACTION_USED_UP = "io.github.abhik9.expirywatch.action.USED_UP"
        const val ACTION_THROWN_AWAY = "io.github.abhik9.expirywatch.action.THROWN_AWAY"
        const val ACTION_SNOOZE = "io.github.abhik9.expirywatch.action.SNOOZE"

        private const val DATA_PREFIX = "expirywatch-action://item/"

        /** Data that tells the actions on different items apart, which extras don't. */
        fun dataUri(itemId: Long?): String = DATA_PREFIX + (itemId?.toString() ?: "all")

        /** The item id in a [dataUri], or `null` for the one without. */
        fun itemIdFrom(dataUri: String?): Long? = dataUri?.removePrefix(DATA_PREFIX)?.toLongOrNull()
    }
}
