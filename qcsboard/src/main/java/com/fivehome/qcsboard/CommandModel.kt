package com.fivehome.qcsboard

internal fun interface CommandModel {
    /** Called on the voice worker with the normalized STT transcript. Return one complete DSL command. */
    fun infer(normalizedText: String): String
}

/**
 * Entry point for the QCS E7 runtime. The runtime adapter owns model loading, the E7 prompt
 * and tokenization. Its output is sent to the backend for DSL parsing and validation.
 */
internal fun createCommandModel(): CommandModel? = null
