package io.github.abhik9.expirywatch.core.ui

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ProductImageTest {
    @Test
    fun acceptsOnlyHttpsCatalogImages() {
        assertTrue(isCatalogImage("https://images.openfoodfacts.org/images/products/sample.jpg"))
        assertTrue(isCatalogImage("https://static.openfoodfacts.org/images/placeholder.svg"))
        for (source in listOf(
            "file:///photo",
            "content://example/photo",
            "http://images.openfoodfacts.org/photo",
            "https://images.openfoodfacts.org.example.com/photo",
            "https://images.openfoodfacts.org@example.com/photo",
            "https://images.openfoodfacts.org:8080/photo",
        )) {
            assertFalse(isCatalogImage(source), source)
        }
    }
}
