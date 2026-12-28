package com.nuvio.app.core.ui

import coil3.size.Size
import coil3.size.SizeResolver

/**
 * Fixed decode size for an image inside a lazy list. Never equal to another instance on purpose: when a list reuses
 * a card for the same title, Compose skips an equal image modifier and Coil, which cleared its request on reuse,
 * never starts it again, leaving the card blank (coil-kt/coil issue 3379).
 */
class CardImageSize(width: Int, height: Int) : SizeResolver {
    private val size = Size(width, height)
    override suspend fun size(): Size = size
}
