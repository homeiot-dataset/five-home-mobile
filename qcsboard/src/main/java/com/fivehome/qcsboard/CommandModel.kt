package com.fivehome.qcsboard

internal fun interface CommandModel {
    /** Called on the voice worker. Return the model's DSL without prose or Markdown. */
    fun infer(recognizedText: String): String
}
