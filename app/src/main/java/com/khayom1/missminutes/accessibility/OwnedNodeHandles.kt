package com.khayom1.missminutes.accessibility

import java.util.IdentityHashMap

/** Owns platform node handles and releases each acquired instance at most once. */
internal class OwnedNodeHandles<T : Any>(
    private val release: (T) -> Unit
) : AutoCloseable {
    private val handles = IdentityHashMap<T, Unit>()
    private var closed = false

    @Synchronized
    fun own(handle: T): T {
        check(!closed) { "Node handle ownership is already closed." }
        handles[handle] = Unit
        return handle
    }

    @Synchronized
    override fun close() {
        if (closed) return
        closed = true
        val pending = handles.keys.toList()
        handles.clear()
        pending.forEach { handle -> runCatching { release(handle) } }
    }
}
