package com.nuvio.tv.ui.util

import org.junit.Assert.assertEquals
import org.junit.Test

class CatalogTitleTest {
    private fun title(name: String, type: String?) = typedCatalogTitle(name, type, "%1\$s movies", "%1\$s shows")

    @Test
    fun `rows read as plain English`() {
        assertEquals("Popular movies", title("Popular", "movie"))
        assertEquals("Popular shows", title("Popular", "series"))
        assertEquals("Featured", title("Featured", "anime"))
    }

    @Test
    fun `a name that already says what it holds is left alone`() {
        assertEquals("Popular Movies", title("Popular Movies", "movie"))
        assertEquals("Trending TV", title("Trending TV", "series"))
        assertEquals("New Series", title("New Series", "series"))
    }
}
