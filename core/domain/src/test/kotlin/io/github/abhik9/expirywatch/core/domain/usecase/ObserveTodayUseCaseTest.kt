package io.github.abhik9.expirywatch.core.domain.usecase

import java.time.Duration
import java.time.InstantSource
import java.time.LocalDate
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest

class ObserveTodayUseCaseTest {
    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun rollsOverAtLocalMidnightAcrossBothClockChanges() = runTest {
        val zone = ZoneId.of("America/New_York")
        for (date in listOf(LocalDate.of(2026, 3, 8), LocalDate.of(2026, 11, 1))) {
            val start = date.atStartOfDay(zone).toInstant()
            val startedAt = testScheduler.currentTime
            val clock = InstantSource { start.plusMillis(testScheduler.currentTime - startedAt) }.withZone(zone)
            val tomorrow = date.plusDays(1)
            assertEquals(listOf(date, tomorrow), ObserveTodayUseCase(clock)().take(2).toList())

            val dayLength = Duration.between(start, tomorrow.atStartOfDay(zone).toInstant()).toMillis()
            assertEquals(dayLength + 1_000, testScheduler.currentTime - startedAt)
        }
    }
}
