package com.nuvio.tv.ui.screens.detail

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RatingPromptRuleTest {
    @Test
    fun `prompts only when the same title goes from unwatched to watched`() {
        val ids = "tt0993846" to null
        assertTrue(shouldPromptRating(Triple("tt0993846", null, false), ids, watched = true))
        // First answer for a title that was already watched: no prompt.
        assertFalse(shouldPromptRating(null, ids, watched = true))
        // Ids resolved differently (e.g. the IMDb id arrived): a fresh baseline, not a change.
        assertFalse(shouldPromptRating(Triple("tmdb:106646", null, false), ids, watched = true))
        assertFalse(shouldPromptRating(Triple("tt0993846", null, true), ids, watched = true))
        assertFalse(shouldPromptRating(Triple("tt0993846", null, true), ids, watched = false))
    }
}
