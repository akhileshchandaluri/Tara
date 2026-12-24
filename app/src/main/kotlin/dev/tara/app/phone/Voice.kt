package dev.tara.app.phone

import kotlinx.coroutines.flow.StateFlow

/** The microphone button: one sentence for the page in front, heard with the same ears that listen when she is awake. */
class Ear(private val ears: Ears) {
    val on: StateFlow<Boolean> get() = ears.asked
    val level: StateFlow<Float> get() = ears.level
    val allowed get() = ears.allowed
    val able get() = ears.able
    /** True when speech can be understood without leaving the phone. */
    val local get() = ears.local

    fun start(heard: (String, Boolean) -> Unit, failed: (String) -> Unit) = ears.once(heard, failed)
    /** Finishes the sentence so far instead of throwing it away. */
    fun finish() = ears.done()
    fun stop() = ears.forget()
}
