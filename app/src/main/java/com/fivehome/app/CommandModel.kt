package com.fivehome.app

import android.util.Log

internal fun interface CommandModel {
    /** Called on the voice worker. Return the model's DSL for one utterance. */
    fun infer(normalizedText: String): String
}

internal fun createCommandModel(): CommandModel = StubCommandModel()

private class StubCommandModel : CommandModel {
    override fun infer(normalizedText: String): String {
        Thread.sleep(500)
        val dsl = "<five_1>(object=2, type=1, value=25)<five_end>"
        Log.i("FiveHome", "[STUB] $dsl")
        return dsl
    }
}
