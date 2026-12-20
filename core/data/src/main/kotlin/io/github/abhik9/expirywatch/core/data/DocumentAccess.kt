package io.github.abhik9.expirywatch.core.data

import android.content.ContentResolver
import android.net.Uri
import androidx.core.net.toUri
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

/** A document picker grants access through a content provider. Reject raw paths and file URLs. */
internal fun String.documentUri(): Uri = toUri().also {
    if (it.scheme != ContentResolver.SCHEME_CONTENT || it.authority.isNullOrBlank()) {
        throw IOException("Expected a content provider document")
    }
}
