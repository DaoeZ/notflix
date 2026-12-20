package com.notflix.mobile.detail

import kotlin.test.Test
import kotlin.test.assertEquals

class NotflixEpisodeRatingsGridTest {
    @Test
    fun ratingTiersFollowTheScore() {
        assertEquals(0, ratingTier(null))
        assertEquals(0, ratingTier(0.0))
        assertEquals(1, ratingTier(5.9))
        assertEquals(2, ratingTier(6.0))
        assertEquals(3, ratingTier(7.4))
        assertEquals(4, ratingTier(8.0))
        assertEquals(5, ratingTier(9.3))
    }
}
