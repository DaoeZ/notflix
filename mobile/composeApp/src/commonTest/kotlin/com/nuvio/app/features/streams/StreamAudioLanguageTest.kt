package com.nuvio.app.features.streams

import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame

class StreamAudioLanguageTest {
    @Test
    fun `sources in the preferred language go first and the rest keep their order`() = runTest {
        val plain = stream("a", "Film 1080p")
        val french = stream("b", "Film 1080p French")
        val spanish = stream("c", "Film 1080p Castellano")
        val subtitled = stream("d", "Film 1080p\nSubs: Spanish")
        val result = audioFirstStreams(listOf(group(plain, french, spanish, subtitled)), setOf("es"))
        assertEquals(listOf(spanish, plain, french, subtitled), result.groups.single().streams)
        assertEquals(setOf(spanish), result.preferred)
    }

    @Test
    fun `a group with nothing to move is left as it was`() = runTest {
        val group = group(stream("a", "Film 1080p"), stream("b", "Film 720p"))
        assertSame(group, audioFirstStreams(listOf(group), setOf("es")).groups.single())
    }

    @Test
    fun `a source already read is not read again`() = runTest {
        val source = stream("a", "Film 1080p")
        val result = audioFirstStreams(listOf(group(source)), setOf("es"), known = mutableMapOf(source to true))
        assertEquals(setOf(source), result.preferred)
    }

    private fun group(vararg streams: StreamItem) =
        AddonStreamGroup(addonName = "Addon", addonId = "addon", streams = streams.toList(), isLoading = false)

    private fun stream(id: String, title: String) = StreamItem(
        name = "Source", title = title, url = "https://example.invalid/$id", addonName = "Addon", addonId = "addon",
    )
}
