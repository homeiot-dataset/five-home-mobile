package com.fivehome.app

import android.content.Context
import android.system.Os
import android.util.Log
import org.json.JSONObject
import java.io.File

internal fun interface CommandModel {
    /** Called on the voice worker. Return the model's DSL for one utterance. */
    fun infer(normalizedText: String): String
}

/**
 * 마음AI가 양자화한 E7 모델(QNN HTP v68, W8A16)을 Genie 로 실행한다.
 * 모델 파일은 앱 전용 폴더 files/llm/ 에 둔다 (llama32_hf_v68.bin, tokenizer.json,
 * genie_config_npu.json, htp_backend_ext_config.json, npu_manifest.json).
 * 생성 시 한 번 모델을 불러오고(약 9초), 이후 명령마다 질의만 한다(약 3초).
 */
internal fun createCommandModel(context: Context): CommandModel = GenieCommandModel(context)

private class GenieCommandModel(context: Context) : CommandModel {
    private val handle: Long
    private val promptPrefix: String
    private val promptSuffix: String

    init {
        val dir = checkNotNull(context.getExternalFilesDir(null)) { "앱 저장 경로를 열 수 없어요." }
            .let { File(it, "llm") }
        val required = listOf(
            "llama32_hf_v68.bin", "tokenizer.json", "genie_config_npu.json",
            "htp_backend_ext_config.json", "npu_manifest.json",
        )
        val missing = required.filterNot { File(dir, it).isFile }
        check(missing.isEmpty()) { "명령 모델 파일이 없어요: ${missing.joinToString()} (${dir.path})" }

        // HTP 스켈레톤 라이브러리를 DSP 가 찾을 수 있게 앱 네이티브 폴더를 알려 준다.
        val libDir = context.applicationInfo.nativeLibraryDir
        Os.setenv("ADSP_LIBRARY_PATH", "$libDir;/vendor/lib/rfsa/adsp;/vendor/dsp/cdsp;/vendor/dsp", true)
        Os.setenv("LD_LIBRARY_PATH", "$libDir:/vendor/lib64", true)

        // 마음AI 설정 그대로 쓰되, 상대 경로만 앱 폴더 절대 경로로 바꾼다.
        val config = JSONObject(File(dir, "genie_config_npu.json").readText())
        val dialog = config.getJSONObject("dialog")
        dialog.getJSONObject("tokenizer").put("path", File(dir, "tokenizer.json").path)
        val engine = dialog.getJSONObject("engine")
        engine.getJSONObject("backend").put("extensions", File(dir, "htp_backend_ext_config.json").path)
        engine.getJSONObject("model").getJSONObject("binary")
            .put("ctx-bins", org.json.JSONArray().put(File(dir, "llama32_hf_v68.bin").path))

        // 프롬프트는 마음AI 묶음의 model_profile (= 학습 시스템 프롬프트 v11) 을 그대로 쓴다.
        val profile = JSONObject(File(dir, "npu_manifest.json").readText()).getJSONObject("model_profile")
        promptPrefix = profile.getString("prompt_prefix")
        promptSuffix = profile.getString("prompt_suffix")

        val started = System.currentTimeMillis()
        handle = GenieNative.create(config.toString())
        check(handle != 0L) { "명령 모델을 불러오지 못했어요. logcat FiveHomeGenie 를 확인해 주세요." }
        Log.i("FiveHome", "명령 모델 준비 ${System.currentTimeMillis() - started}ms")
    }

    @Synchronized
    override fun infer(normalizedText: String): String {
        val started = System.currentTimeMillis()
        val raw = GenieNative.query(handle, promptPrefix + normalizedText + promptSuffix)
            ?: error("명령 모델 추론에 실패했어요.")
        val output = dropUndefinedFive0Value(raw)
        Log.i("FiveHome", "모델 ${System.currentTimeMillis() - started}ms: $normalizedText -> $raw" +
            if (output != raw) " (정리: $output)" else "")
        return output
    }
}

// five_0(켜기·끄기)은 object, type 두 인자만 정의돼 있다. 양자화 모델이 가끔
// "<five_0>(object=4, type=2, value=2)"처럼 정의되지 않은 value 를 붙이는데(보드 평가 408문장 중 3건),
// 백엔드 엄격 모드가 이를 거부하므로 DSL 형식 규칙에 따라 value 만 떼어 낸다. 문장별 규칙이 아니다.
private val FIVE0_EXTRA_VALUE = Regex("""^(<five_0>\(object=\d+, type=\d+), value=-?\d+(\)<five_end>)""")

internal fun dropUndefinedFive0Value(output: String): String =
    FIVE0_EXTRA_VALUE.replace(output.trim(), "$1$2")

internal object GenieNative {
    init {
        System.loadLibrary("fivehome_genie")
    }

    @JvmStatic external fun create(configJson: String): Long
    @JvmStatic external fun query(handle: Long, prompt: String): String?
    @JvmStatic external fun free(handle: Long)
}
