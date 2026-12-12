package io.github.abhik9.expirywatch.core.domain.usecase

import io.github.abhik9.expirywatch.core.model.Item
import java.text.Normalizer
import java.util.Locale

/** Both stock and History match all words, in any order, across the same product details. */
class ItemSearch(query: String) {
    private val terms = query.normalizedForSearch().split(' ').filter { it.isNotEmpty() }

    fun matches(item: Item): Boolean {
        if (terms.isEmpty()) return true
        val text = item.searchableText()
        return terms.all { it in text }
    }
}

private fun Item.searchableText(): String = listOfNotNull(
    name,
    brand,
    barcode,
    notes,
    category?.name,
    location?.name,
    customGroup?.name,
).joinToString(separator = " ").normalizedForSearch()

private val combiningMarks = "\\p{Mn}+".toRegex()

/** Lower-cases and strips accents, so "creme" finds "Crème fraîche". */
internal fun String.normalizedForSearch(): String =
    Normalizer.normalize(this, Normalizer.Form.NFD)
        .replace(combiningMarks, "")
        .lowercase(Locale.ROOT)
        .trim()
