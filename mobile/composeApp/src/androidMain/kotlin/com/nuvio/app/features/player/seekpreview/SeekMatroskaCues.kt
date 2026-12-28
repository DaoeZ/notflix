package com.nuvio.app.features.player.seekpreview

/** One entry of an MKV's index: [cluster] counts from the segment's data, [block] from the cluster's. */
internal class SeekCue(val timeUs: Long, val cluster: Long, val block: Long?)

/**
 * The entries of [track] in the index found in [bytes]. Media3 keeps the cluster of each one but not the
 * place inside it, and a 4K cluster is several MB. Times are taken as milliseconds, what nearly every file
 * uses; the caller checks them. Empty when there is no index or it is damaged.
 */
internal fun seekCues(bytes: ByteArray, track: Int): List<SeekCue> {
    for (at in 0 until bytes.size - 6) {
        // The same id also appears in the file's table of contents; the real one is followed by an entry.
        if (bytes[at] != 0x1C.toByte() || bytes[at + 1] != 0x53.toByte() || bytes[at + 2] != 0xBB.toByte() || bytes[at + 3] != 0x6B.toByte()) continue
        val cues = runCatching {
            buildList {
                val body = EbmlCursor(bytes, at + 4).element(bytes.size)
                body.children { id, point ->
                    if (id != 0xBB) return@children
                    var time = -1L
                    point.children { pointId, value ->
                        if (pointId == 0xB3) time = value.number()
                        if (pointId != 0xB7) return@children
                        var owner = -1L
                        var cluster = -1L
                        var block: Long? = null
                        value.children { fieldId, field ->
                            when (fieldId) {
                                0xF7 -> owner = field.number()
                                0xF1 -> cluster = field.number()
                                0xF0 -> block = field.number()
                            }
                        }
                        if (owner == track.toLong() && time >= 0 && cluster >= 0) add(SeekCue(time * 1_000L, cluster, block))
                    }
                }
            }
        }.getOrDefault(emptyList())
        if (cues.isNotEmpty()) return cues
    }
    return emptyList()
}

/**
 * [bytes] start one byte after a cluster's id plus the place of a block in it, which is the block itself or
 * up to 7 bytes before, as the cluster's size takes 1 to 8 bytes. Returns a cluster that starts with that
 * block, or null when there is no block of [track] there.
 */
internal fun seekBlockInCluster(bytes: ByteArray, track: Int): ByteArray? {
    val start = (0..7).firstOrNull { at -> runCatching { isBlockOf(bytes, at, track) }.getOrDefault(false) } ?: return null
    return CLUSTER_START + bytes.copyOfRange(start, bytes.size)
}

private fun isBlockOf(bytes: ByteArray, at: Int, track: Int): Boolean {
    val cursor = EbmlCursor(bytes, at)
    val id = cursor.id()
    if (id != 0xA3 && id != 0xA0) return false
    cursor.size()
    if (id == 0xA0) {
        if (cursor.id() != 0xA1) return false
        cursor.size()
    }
    return cursor.size() == track.toLong()
}

// A cluster of nearly endless size, at time 0: only its first picture is read, and its time is known already.
private val CLUSTER_START = intArrayOf(0x1F, 0x43, 0xB6, 0x75, 0x01, 0, 0, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0xE7, 0x81, 0)
    .map { it.toByte() }.toByteArray()

/** Just enough EBML to walk an index. Anything out of bounds throws. */
private class EbmlCursor(private val bytes: ByteArray, private var at: Int, private val end: Int = bytes.size) {
    fun id(): Int {
        val length = Integer.numberOfLeadingZeros(bytes[at].toInt() and 0xFF) - 23
        require(length <= 4)
        return take(length).toInt()
    }

    fun size(): Long {
        val length = Integer.numberOfLeadingZeros(bytes[at].toInt() and 0xFF) - 23
        require(length <= 8)
        return take(length) and (1L shl 7 * length) - 1
    }

    fun number(): Long = take(end - at)

    /** The element whose size comes next, not past [limit]. */
    fun element(limit: Int): EbmlCursor {
        val size = size()
        require(size <= limit - at)
        return EbmlCursor(bytes, at, at + size.toInt()).also { at += size.toInt() }
    }

    inline fun children(visit: (Int, EbmlCursor) -> Unit) {
        while (at < end) visit(id(), element(end))
    }

    private fun take(length: Int): Long {
        require(length in 0..8 && at + length <= end)
        var value = 0L
        repeat(length) { value = value shl 8 or (bytes[at++].toLong() and 0xFF) }
        return value
    }
}
