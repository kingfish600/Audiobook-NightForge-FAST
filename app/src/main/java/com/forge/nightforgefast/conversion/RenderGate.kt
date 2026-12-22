package com.forge.nightforgefast.conversion

import java.util.concurrent.atomic.AtomicBoolean

/**
 * Process-wide "one render at a time" gate.
 *
 * The TTS engine is a single serialized ONNX session, and the progress UI and
 * notification both show exactly one run. Two books rendering at once would
 * interleave chunks and fight over that state, so a worker that cannot enter
 * retries through WorkManager instead.
 */
internal object RenderGate {
    private val held = AtomicBoolean(false)

    /** True when the caller now owns the gate (must [release] it). */
    fun tryAcquire(): Boolean = held.compareAndSet(false, true)

    fun release() {
        held.set(false)
    }

    val isHeld: Boolean get() = held.get()
}
