package io.github.abhik9.expirywatch.core.domain.usecase

import io.github.abhik9.expirywatch.core.domain.repository.ItemRepository
import io.github.abhik9.expirywatch.core.domain.repository.UserSettingsRepository
import io.github.abhik9.expirywatch.core.model.ExpiryStatus
import io.github.abhik9.expirywatch.core.model.Item
import java.time.LocalDate
import java.util.Locale
import javax.inject.Inject
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

/** A snapshot of active items, soonest to expire first, for reminders and the widget. */
data class ExpirySummary(
    val items: List<ItemWithExpiry>,
    val today: LocalDate,
) {
    val expired: List<ItemWithExpiry> = items.filter { it.status == ExpiryStatus.EXPIRED }
    val expiringSoon: List<ItemWithExpiry> = items.filter { it.status == ExpiryStatus.EXPIRING_SOON }

    /** The expired and soon-to-expire items whose reminders are snoozed today. */
    val snoozed: List<ItemWithExpiry> = items.filter {
        it.status != ExpiryStatus.FRESH && it.item.isReminderSnoozed(today)
    }

    /**
     * What the reminder's "Snooze all" snoozes: everything in it, or only the expired items unless
     * [includeExpiringSoon].
     */
    fun toSnoozeAll(
        includeExpiringSoon: Boolean,
    ): List<ItemWithExpiry> = if (includeExpiringSoon) expired + expiringSoon else expired

    /**
     * The unsnoozed items needing attention today. Expired items are optional, according to
     * [remindAboutExpired]. The full snapshot remains available to the widget.
     */
    fun forReminder(remindAboutExpired: Boolean): ExpirySummary = copy(
        items = items.filter { entry ->
            entry.status != ExpiryStatus.FRESH && !entry.item.isReminderSnoozed(today) &&
                (remindAboutExpired || entry.status != ExpiryStatus.EXPIRED)
        },
    )
}

class GetExpirySummaryUseCase @Inject constructor(
    private val itemRepository: ItemRepository,
    private val settingsRepository: UserSettingsRepository,
    private val observeToday: ObserveTodayUseCase,
) {
    suspend operator fun invoke(): ExpirySummary = summarize(
        items = itemRepository.getActiveItems(),
        expiringSoonDays = settingsRepository.settings.first().expiringSoonDays,
        today = observeToday().first(),
    )

    /** The summary, updated whenever items, the settings or the date change. */
    fun observe(): Flow<ExpirySummary> = combine(
        itemRepository.observeActiveItems(),
        settingsRepository.settings.map { it.expiringSoonDays }.distinctUntilChanged(),
        observeToday(),
    ) { items, expiringSoonDays, today ->
        summarize(items, expiringSoonDays, today)
    }

    private fun summarize(items: List<Item>, expiringSoonDays: Int, today: LocalDate): ExpirySummary {
        // The widget needs every active item in expiry order. Reminders use a filtered copy.
        val entries = items.map { it.withExpiry(today, expiringSoonDays) }
            .sortedWith(compareBy<ItemWithExpiry> { it.daysUntilExpiry }.thenBy { it.item.name.lowercase(Locale.ROOT) })
        return ExpirySummary(items = entries, today = today)
    }
}
