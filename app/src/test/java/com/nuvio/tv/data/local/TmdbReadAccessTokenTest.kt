package com.nuvio.tv.data.local

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TmdbReadAccessTokenTest {
    private val token = "eyJhbGciOiJIUzI1NiJ9.eyJhdWQiOiJ4In0.c2lnbmF0dXJl"

    @Test fun `the long read access token is recognised and the short key is not`() {
        assertTrue(isTmdbReadAccessToken(token))
        assertTrue(isTmdbReadAccessToken("  $token "))
        assertFalse(isTmdbReadAccessToken("0123456789abcdef0123456789abcdef"))
        assertFalse(isTmdbReadAccessToken(""))
    }

    @Test fun `a pasted token falls back to the build key while a real key wins`() {
        val withToken = NotflixIntegrationConfig(builtInTmdbApiKey = "build") { NotflixIntegrationCredentials(tmdbApiKey = token) }
        assertEquals("build", withToken.tmdbApiKey())
        assertTrue(withToken.isTmdbBuiltInKeyInUse())
        val withKey = NotflixIntegrationConfig(builtInTmdbApiKey = "build") { NotflixIntegrationCredentials(tmdbApiKey = "mine") }
        assertEquals("mine", withKey.tmdbApiKey())
        assertFalse(withKey.isTmdbBuiltInKeyInUse())
    }
}
