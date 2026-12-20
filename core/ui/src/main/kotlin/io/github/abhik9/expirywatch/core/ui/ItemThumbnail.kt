package io.github.abhik9.expirywatch.core.ui

import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import io.github.abhik9.expirywatch.core.designsystem.component.EmojiAvatar
import io.github.abhik9.expirywatch.core.model.Item

/**
 * The product photo when there is one (e.g. from Open Food Facts), otherwise the category emoji.
 */
@Composable
fun ItemThumbnail(
    item: Item,
    modifier: Modifier = Modifier,
    size: Dp = 44.dp,
) {
    ProductImage(item.imageUrl, modifier.size(size).clip(CircleShape)) {
        EmojiAvatar(
            emoji = item.category?.emoji ?: DEFAULT_EMOJI,
            modifier = modifier,
            size = size,
            containerColor = MaterialTheme.colorScheme.secondaryContainer,
        )
    }
}

private const val DEFAULT_EMOJI = "📦"

/**
 * All thumbnails, including those restored from backups, go through this gate before Coil can
 * interpret a string as a local path, content URI or network request. Keep the original data
 * intact so older backups still round-trip. The image client also disables HTTP redirects.
 */
@Composable
fun ProductImage(url: String?, modifier: Modifier = Modifier, fallback: @Composable () -> Unit = {}) {
    var failed by remember(url) { mutableStateOf(false) }
    if (url == null || failed || !isCatalogImage(url)) {
        fallback()
        return
    }
    AsyncImage(
        model = url,
        contentDescription = null,
        modifier = modifier,
        contentScale = ContentScale.Crop,
        onError = { failed = true },
    )
}

// The trailing slash fixes the whole authority, excluding user info, ports and lookalike hosts.
internal fun isCatalogImage(url: String): Boolean =
    url.startsWith("https://images.openfoodfacts.org/") || url.startsWith("https://static.openfoodfacts.org/")
