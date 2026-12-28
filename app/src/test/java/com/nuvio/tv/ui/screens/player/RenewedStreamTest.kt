package com.nuvio.tv.ui.screens.player

import com.nuvio.tv.domain.model.Stream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RenewedStreamTest {

    private fun stream(url: String?, name: String, description: String? = null, infoHash: String? = null) = Stream(
        name = name,
        title = null,
        description = description,
        url = url,
        ytId = null,
        infoHash = infoHash,
        fileIdx = null,
        externalUrl = null,
        behaviorHints = null,
        addonName = "Addon",
        addonLogo = null
    )

    @Test
    fun `only the same source is taken as the renewed link`() {
        val other = stream("https://cdn.example.com/b", "1080p", "Other release")
        val same = stream("https://cdn.example.com/new", "2160p", "Release")
        assertEquals(same, findRenewedStream(listOf(other, same), null, null, "2160p", "Release"))
        assertNull(findRenewedStream(listOf(other), null, null, "2160p", "Release"))
    }

    @Test
    fun `the torrent hash decides over the name, and a source without its own link is skipped`() {
        val sameName = stream("https://cdn.example.com/b", "2160p", infoHash = "other")
        val sameHash = stream("https://cdn.example.com/new", "2160p HDR", infoHash = "ABC")
        assertEquals(sameHash, findRenewedStream(listOf(sameName, sameHash), "abc", null, "2160p", null))
        assertNull(findRenewedStream(listOf(stream(null, "2160p", infoHash = "abc")), "abc", null, "2160p", null))
    }
}
