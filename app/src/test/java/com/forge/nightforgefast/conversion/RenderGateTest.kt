package com.forge.nightforgefast.conversion

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Only one render may hold the gate; a second worker must be told to retry. */
class RenderGateTest {

    @Test
    fun onlyOneOwnerAtATime() {
        assertTrue("first caller acquires", RenderGate.tryAcquire())
        try {
            assertTrue(RenderGate.isHeld)
            assertFalse("second caller is refused", RenderGate.tryAcquire())
        } finally {
            RenderGate.release()
        }
        assertFalse(RenderGate.isHeld)
    }

    @Test
    fun releaseLetsTheNextCallerIn() {
        assertTrue(RenderGate.tryAcquire())
        RenderGate.release()
        assertTrue("gate is reusable after release", RenderGate.tryAcquire())
        RenderGate.release()
    }
}
