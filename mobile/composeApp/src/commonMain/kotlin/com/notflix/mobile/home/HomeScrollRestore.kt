package com.notflix.mobile.home

internal data class HomeScrollAnchor(val row: String, val offset: Int)

/** One restoration per entry. A real scroll always wins over a late catalogue response. */
internal class HomeScrollRestore(saved: HomeScrollAnchor?) {
    private var pending = saved

    fun target(keys: List<String>): Pair<Int, Int>? {
        val anchor = pending ?: return null
        val index = keys.indexOf(anchor.row)
        if (index < 0) return null
        pending = null
        return index to anchor.offset
    }

    fun userMoved() { pending = null }

    fun canSave(): Boolean = pending == null
}
