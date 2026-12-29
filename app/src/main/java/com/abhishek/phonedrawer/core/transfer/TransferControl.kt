package com.abhishek.phonedrawer.core.transfer

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first

/** Lets the UI steer a running job. Cancellation is ordinary coroutine cancellation. */
class TransferControl(
    private val onConflict: suspend (Conflict) -> ConflictDecision = { ConflictDecision(ConflictAction.SKIP) },
) {
    private val paused = MutableStateFlow(false)
    val isPaused get() = paused.value

    fun pause() {
        paused.value = true
    }

    fun resume() {
        paused.value = false
    }

    /** Called between buffers, so pausing or cancelling takes effect within one chunk. */
    suspend fun checkpoint() {
        currentCoroutineContext().ensureActive()
        if (paused.value) paused.first { !it }
    }

    suspend fun resolve(conflict: Conflict): ConflictDecision = onConflict(conflict)
}
