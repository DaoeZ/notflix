package com.nuvio.tv.core.player

import com.nuvio.tv.core.streams.badgeBatches
import com.nuvio.tv.data.local.normalizeAudioLanguageCodes
import com.nuvio.tv.domain.model.Stream
import org.junit.Assert.assertEquals
import org.junit.Test

class PreferredAudioOrderTest {
    private val sources = listOf(
        "Movie 2160p WEB-DL", "Movie 1080p [Esp]\n🇪🇸 🇬🇧", "Movie 1080p Castellano", "Movie 1080p VOSE",
        "Movie MULTI 1080p", "Movie Dual ITA ENG", "Movie VOSTFR", "Movie TRUEFRENCH 720p", "Movie PLDUB",
        "Movie Hindi Dubbed", "Movie 🇩🇪 2160p", "Movie Audio: Japanese\nSubs: English", "Movie HEB", "Movie [Latino]"
    ).mapIndexed { index, text -> source("Addon ${index % 3}", text) }

    @Test
    fun `the order is the one that reading every language of every source gives`() {
        listOf(setOf("es"), setOf("en"), setOf("fr", "en"), setOf("pl"), setOf("iw"), setOf("de", "it"), setOf("xx"), emptySet())
            .forEach { codes ->
                val (first, rest) = sources.partition { stream ->
                    val all = StreamAutoPlaySelector.classifyPriorityAudio(stream)
                    codes.isEmpty() || normalizeAudioLanguageCodes(codes).any { all.matches(it) }
                }
                assertEquals("$codes", first + rest, PreferredAudioOrder(codes).order(sources))
            }
    }

    @Test
    fun `sources that arrive later are placed too`() {
        val order = PreferredAudioOrder(setOf("es"))
        order.order(sources.take(1))
        assertEquals(
            listOf(sources[1], sources[2], sources[13]),
            order.order(sources).take(3)
        )
    }

    @Test
    fun `badge batches cover every source once and in order`() {
        listOf(0, 1, 5, 6, 500).forEach { n -> assertEquals((0 until n).toList(), List(n) { it }.badgeBatches().flatten().toList()) }
        assertEquals(7, List(500) { it }.badgeBatches().count())
    }

    private fun source(addon: String, text: String) = Stream(
        name = "[RD+] $addon", title = text, description = null, url = "https://example.invalid/${text.hashCode()}",
        ytId = null, infoHash = null, fileIdx = null, externalUrl = null, behaviorHints = null,
        addonName = addon, addonLogo = null
    )
}
