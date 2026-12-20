package io.github.abhik9.expirywatch.core.data

import java.io.IOException
import kotlinx.coroutines.CancellationException

/** A provider can report revoked access or an unavailable document via a runtime exception.
 * Expose the same IO contract to all callers, without swallowing structured cancellation.
 */
internal inline fun <T> accessDocument(block: () -> T): T = try {
    block()
} catch (e: CancellationException) {
    throw e
} catch (e: RuntimeException) {
    throw IOException("Document provider failed", e)
}
