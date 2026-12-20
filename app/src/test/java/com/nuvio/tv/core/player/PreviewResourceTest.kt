package com.nuvio.tv.core.player

import org.junit.Test
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame

class PreviewResourceTest {
    @Test fun failedSetupReleasesOnceAndDisablesReads() {
        var opens = 0
        var releases = 0
        val reader = PreviewResource({ ++opens }, { error("unsupported") }, { releases++ })
        repeat(40) { assertNull(reader.get()) }
        reader.close()
        assertEquals(1, opens)
        assertEquals(1, releases)
    }

    @Test fun repeatedReadsShareOneReaderAndCloseIsFinal() {
        var releases = 0
        val reader = PreviewResource({ Any() }, {}, { releases++ })
        val first = requireNotNull(reader.get())
        repeat(40) { assertSame(first, reader.get()) }
        repeat(2) { reader.close() }
        assertNull(reader.get())
        assertEquals(1, releases)
    }

    @Test fun releaseBeforeReadDoesNotOpenSource() {
        val reader = PreviewResource<Any>({ error("unexpected open") }, {}, {})
        reader.close()
        assertNull(reader.get())
    }
}
