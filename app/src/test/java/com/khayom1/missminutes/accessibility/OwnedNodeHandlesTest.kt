package com.khayom1.missminutes.accessibility

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class OwnedNodeHandlesTest {
    private data class EqualHandle(val id: Int)

    @Test
    fun releasesEachIdentityOnceAndCloseIsIdempotent() {
        val first = EqualHandle(1)
        val equalButDistinct = EqualHandle(1)
        val released = mutableListOf<EqualHandle>()
        val owner = OwnedNodeHandles<EqualHandle> { released += it }

        owner.own(first)
        owner.own(first)
        owner.own(equalButDistinct)
        owner.close()
        owner.close()

        assertEquals(2, released.size)
        assertTrue(released.any { it === first })
        assertTrue(released.any { it === equalButDistinct })
    }

    @Test
    fun releaseFailureDoesNotPreventOtherHandlesFromBeingReleased() {
        val failing = Any()
        val succeeding = Any()
        val released = mutableListOf<Any>()
        val owner = OwnedNodeHandles<Any> { handle ->
            if (handle === failing) error("fixture release failure")
            released += handle
        }

        owner.own(failing)
        owner.own(succeeding)
        owner.close()

        assertEquals(listOf(succeeding), released)
    }

    @Test
    fun cannotAcquireAnotherHandleAfterClose() {
        val owner = OwnedNodeHandles<Any> {}
        owner.close()

        assertThrows(IllegalStateException::class.java) {
            owner.own(Any())
        }
    }
}
