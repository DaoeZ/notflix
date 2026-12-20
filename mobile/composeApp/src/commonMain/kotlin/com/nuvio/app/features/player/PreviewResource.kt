package com.nuvio.app.features.player

// All access runs on the loader's serial dispatcher, including disposal.
internal class PreviewResource<T : Any>(
    private val create: () -> T,
    private val configure: (T) -> Unit,
    private val dispose: (T) -> Unit,
) {
    private var current: T? = null
    private var closed = false

    fun get(): T? {
        if (closed) return null
        current?.let { return it }
        return try {
            val value = create()
            current = value
            configure(value)
            value
        } catch (_: Exception) {
            close()
            null
        }
    }

    fun close() {
        closed = true
        val value = current ?: return
        current = null
        runCatching { dispose(value) }
    }
}
