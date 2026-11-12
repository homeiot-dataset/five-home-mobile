package com.fivehome.app

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.SystemClock
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

internal object BoardAudioRecorder {
    private const val CHANNEL_CONFIG = AudioFormat.CHANNEL_IN_MONO
    private const val AUDIO_FORMAT = AudioFormat.ENCODING_PCM_16BIT
    private const val RECORD_TIMEOUT_MS = 8_000L
    private const val MODEL_RATE = 16_000
    private const val WINDOW = 512
    private const val ROUTE_TIMEOUT_MS = 1_500L
    private val supportedRates = intArrayOf(48_000, 16_000)

    @Synchronized
    fun recordUsbMic(
        context: Context,
        onRecording: () -> Unit,
        checkActive: () -> Unit,
        keepListening: () -> Boolean,
        onWindow: (FloatArray) -> Boolean
    ) {
        checkActive()
        if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            throw SecurityException("마이크 권한이 필요합니다.")
        }

        val manager = context.getSystemService(AudioManager::class.java)
            ?: error("보드의 오디오 서비스를 사용할 수 없습니다.")
        val usb = manager.getDevices(AudioManager.GET_DEVICES_INPUTS).firstOrNull {
            it.type == AudioDeviceInfo.TYPE_USB_HEADSET ||
                it.type == AudioDeviceInfo.TYPE_USB_DEVICE ||
                it.type == AudioDeviceInfo.TYPE_USB_ACCESSORY
        } ?: error("USB 마이크를 찾지 못했어요. 보드에 마이크를 연결해 주세요.")

        val recorder = startUsbRecorder(usb, checkActive)
        try {
            val ratio = recorder.sampleRate / MODEL_RATE
            val pcm = ShortArray(WINDOW * ratio)
            val samples = FloatArray(WINDOW)
            val history = if (ratio == 3) FloatArray(pcm.size + filter.size - 1) else null
            var offset = 0
            val deadline = SystemClock.elapsedRealtime() + RECORD_TIMEOUT_MS
            onRecording()
            while (SystemClock.elapsedRealtime() < deadline && keepListening()) {
                checkActive()
                val read = recorder.read(pcm, offset, pcm.size - offset, AudioRecord.READ_NON_BLOCKING)
                if (read < 0) error("USB 마이크에서 음성을 읽지 못했어요. (AudioRecord: $read)")
                if (read == 0) {
                    Thread.sleep(5)
                    continue
                }
                offset += read
                if (offset == pcm.size) {
                    offset = 0
                    if (history == null) {
                        for (i in pcm.indices) samples[i] = pcm[i] / 32768f
                    } else {
                        downsample(pcm, history, samples)
                    }
                    if (!onWindow(samples)) break
                }
            }
            check(recorder.routedDevice?.id == usb.id) {
                "녹음 중 USB 마이크 연결이 끊겼어요."
            }
        } finally {
            releaseRecorder(recorder)
        }
    }

    // The same low-pass kernel as the QCS prototype, with history carried across VAD windows.
    private val filter = DoubleArray(97) { index ->
        val n = index - 48
        val cutoff = 0.30
        val sinc = if (n == 0) 1.0 else sin(PI * cutoff * n) / (PI * cutoff * n)
        val window = 0.42 - 0.5 * cos(2.0 * PI * index / 96) + 0.08 * cos(4.0 * PI * index / 96)
        cutoff * sinc * window
    }.let { kernel ->
        val sum = kernel.sum()
        DoubleArray(kernel.size) { kernel[it] / sum }
    }

    private fun downsample(pcm: ShortArray, history: FloatArray, output: FloatArray) {
        val overlap = filter.size - 1
        for (i in pcm.indices) history[overlap + i] = pcm[i] / 32768f
        for (i in output.indices) {
            var sum = 0.0
            for (tap in filter.indices) sum += history[i * 3 + tap] * filter[tap]
            output[i] = sum.toFloat()
        }
        history.copyInto(history, 0, pcm.size)
    }

    private fun startUsbRecorder(usb: AudioDeviceInfo, checkActive: () -> Unit): AudioRecord {
        var lastError: RuntimeException? = null
        for (rate in supportedRates) {
            checkActive()
            try {
                return startRecorderAtRate(usb, rate, checkActive)
            } catch (error: SecurityException) {
                throw error
            } catch (error: RuntimeException) {
                lastError = error
            }
        }
        checkActive()
        throw IllegalStateException(
            lastError?.message ?: "48kHz 또는 16kHz로 USB 마이크 녹음을 시작하지 못했어요.",
            lastError
        )
    }

    private fun startRecorderAtRate(usb: AudioDeviceInfo, rate: Int, checkActive: () -> Unit): AudioRecord {
        val minBufferBytes = AudioRecord.getMinBufferSize(rate, CHANNEL_CONFIG, AUDIO_FORMAT)
        check(minBufferBytes > 0) { "${rate / 1_000}kHz로 오디오 버퍼를 만들 수 없어요." }
        val recorder = AudioRecord(
            MediaRecorder.AudioSource.VOICE_RECOGNITION,
            rate,
            CHANNEL_CONFIG,
            AUDIO_FORMAT,
            minBufferBytes * 2
        )
        var started = false
        try {
            check(recorder.state == AudioRecord.STATE_INITIALIZED && recorder.sampleRate == rate) {
                "${rate / 1_000}kHz로 AudioRecord를 초기화하지 못했어요."
            }
            check(recorder.setPreferredDevice(usb)) { "USB 마이크를 녹음 입력으로 선택하지 못했어요." }
            recorder.startRecording()
            check(recorder.recordingState == AudioRecord.RECORDSTATE_RECORDING) {
                "AudioRecord 녹음을 시작하지 못했어요."
            }
            val deadline = SystemClock.elapsedRealtime() + ROUTE_TIMEOUT_MS
            // Android reports the actual device only while recording is active.
            while (recorder.routedDevice?.id != usb.id && SystemClock.elapsedRealtime() < deadline) {
                checkActive()
                Thread.sleep(20)
            }
            check(recorder.routedDevice?.id == usb.id) { "실제 녹음 입력이 USB 마이크로 연결되지 않았어요." }
            started = true
            return recorder
        } finally {
            if (!started) releaseRecorder(recorder)
        }
    }

    private fun releaseRecorder(recorder: AudioRecord) {
        try {
            if (recorder.recordingState == AudioRecord.RECORDSTATE_RECORDING) recorder.stop()
        } catch (_: IllegalStateException) {
            // The input may have disconnected while recording.
        } finally {
            recorder.release()
        }
    }

}
