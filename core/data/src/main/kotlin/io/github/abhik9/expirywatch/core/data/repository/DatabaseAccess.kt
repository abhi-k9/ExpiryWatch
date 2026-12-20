package io.github.abhik9.expirywatch.core.data.repository

import android.database.sqlite.SQLiteException
import java.io.IOException

/** Translate storage failures after Room unwinds the transaction. Cancellation still propagates. */
internal inline fun <T> reportingFailures(block: () -> T): T = try {
    block()
} catch (e: SQLiteException) {
    throw IOException("Could not read or write app data", e)
}
