package com.fivehome.qcsboard

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.SystemClock
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

internal object BoardAudioRecorder {
    private const val CHANNEL_CONFIG = AudioFormat.CHANNEL_IN_MONO
    private const val AUDIO_FORMAT = AudioFormat.ENCODING_PCM_16BIT
    private const val RECORD_SECONDS = 5
    private const val CHUNK_SAMPLES = 960
    private const val READ_TIMEOUT_MS = 8_000L
    private const val ROUTE_TIMEOUT_MS = 1_500L
    private val supportedRates = intArrayOf(48_000, 16_000)

    data class Recording(
        val deviceName: String,
        val sampleRate: Int,
        val samples: ShortArray,
        val emptyReads: Int
    )

    @Synchronized
    fun recordUsbMic(context: Context, onRecording: () -> Unit = {}): Recording {
        if (Thread.currentThread().isInterrupted) throw InterruptedException()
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

        val recorder = startUsbRecorder(usb)
        try {
            val sampleRate = recorder.sampleRate
            val samples = ShortArray(sampleRate * RECORD_SECONDS)
            val deadline = SystemClock.elapsedRealtime() + READ_TIMEOUT_MS
            var offset = 0
            var emptyReads = 0
            onRecording()
            while (offset < samples.size && SystemClock.elapsedRealtime() < deadline) {
                if (Thread.currentThread().isInterrupted) throw InterruptedException()
                val read = recorder.read(
                    samples,
                    offset,
                    minOf(CHUNK_SAMPLES, samples.size - offset),
                    AudioRecord.READ_NON_BLOCKING
                )
                when {
                    read > 0 -> offset += read
                    read == 0 -> {
                        emptyReads++
                        Thread.sleep(5)
                    }
                    else -> error("USB 마이크에서 음성을 읽지 못했어요. (AudioRecord: $read)")
                }
            }
            check(recorder.routedDevice?.id == usb.id) {
                "녹음 중에 USB 마이크 연결이 끊겼거나 입력 장치가 바뀌었어요."
            }
            check(offset == samples.size) { "5초 분량을 녹음하지 못했어요. USB 마이크 연결을 확인해 주세요." }
            return Recording(usb.productName.toString(), sampleRate, samples, emptyReads)
        } finally {
            releaseRecorder(recorder)
        }
    }

    private fun startUsbRecorder(usb: AudioDeviceInfo): AudioRecord {
        var lastError: RuntimeException? = null
        for (rate in supportedRates) {
            try {
                return startRecorderAtRate(usb, rate)
            } catch (error: SecurityException) {
                throw error
            } catch (error: RuntimeException) {
                lastError = error
            }
        }
        throw IllegalStateException(
            lastError?.message ?: "48kHz 또는 16kHz로 USB 마이크 녹음을 시작하지 못했어요.",
            lastError
        )
    }

    private fun startRecorderAtRate(usb: AudioDeviceInfo, rate: Int): AudioRecord {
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

    fun writeWav(file: File, recording: Recording) {
        val dataSize = recording.samples.size * 2
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
        header.put("RIFF".toByteArray(Charsets.US_ASCII))
        header.putInt(36 + dataSize)
        header.put("WAVEfmt ".toByteArray(Charsets.US_ASCII))
        header.putInt(16)
        header.putShort(1) // PCM
        header.putShort(1) // Mono
        header.putInt(recording.sampleRate)
        header.putInt(recording.sampleRate * 2)
        header.putShort(2)
        header.putShort(16)
        header.put("data".toByteArray(Charsets.US_ASCII))
        header.putInt(dataSize)

        val pcm = ByteBuffer.allocate(dataSize).order(ByteOrder.LITTLE_ENDIAN)
        pcm.asShortBuffer().put(recording.samples)
        file.outputStream().buffered().use { output ->
            output.write(header.array())
            output.write(pcm.array())
        }
    }
}
