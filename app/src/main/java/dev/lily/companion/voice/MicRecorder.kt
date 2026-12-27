package dev.lily.companion.voice

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import java.io.ByteArrayOutputStream

/**
 * Hold-to-talk mic capture.
 *
 * Records 16 kHz mono 16-bit PCM while the button is held, then wraps it in a WAV
 * header and hands the bytes to LilyApi.transcribe — the PC's Whisper does the
 * hearing. The phone is only the ear; nothing is transcribed on-device, and nothing
 * ever goes to the cloud.
 */
class MicRecorder {

    private var record: AudioRecord? = null
    private val pcm = ByteArrayOutputStream()
    private var thread: Thread? = null

    @Volatile
    private var recording = false

    val isRecording: Boolean get() = recording

    /** Begin capturing. Returns false if the mic could not start. */
    @SuppressLint("MissingPermission")
    fun start(): Boolean {
        if (recording) return true
        val sampleRate = SAMPLE_RATE
        val channel = AudioFormat.CHANNEL_IN_MONO
        val format = AudioFormat.ENCODING_PCM_16BIT
        val minBuf = AudioRecord.getMinBufferSize(sampleRate, channel, format)
        if (minBuf <= 0) return false

        val rec = runCatching {
            AudioRecord(MediaRecorder.AudioSource.MIC, sampleRate, channel, format, minBuf * 4)
        }.getOrNull() ?: return false
        if (rec.state != AudioRecord.STATE_INITIALIZED) {
            rec.release()
            return false
        }

        pcm.reset()
        recording = true
        record = rec
        thread = Thread {
            val buf = ByteArray(minBuf)
            try {
                rec.startRecording()
                while (recording) {
                    val n = rec.read(buf, 0, buf.size)
                    if (n > 0) pcm.write(buf, 0, n)
                }
            } catch (_: Exception) {
                // stopped or a mic glitch — we still have whatever was captured
            }
        }.also { it.start() }
        return true
    }

    /** Stop capturing and return the WAV bytes, or null if nothing was heard. */
    fun stop(): ByteArray? {
        if (!recording) return null
        recording = false
        runCatching { thread?.join(600) }
        thread = null
        runCatching { record?.stop() }
        runCatching { record?.release() }
        record = null
        val data = pcm.toByteArray()
        if (data.isEmpty()) return null
        return wrapWav(data)
    }

    fun destroy() {
        recording = false
        runCatching { thread?.join(300) }
        thread = null
        runCatching { record?.release() }
        record = null
    }

    /** Prepend a canonical 44-byte WAV header (PCM, mono, 16-bit) to the raw samples. */
    private fun wrapWav(data: ByteArray): ByteArray {
        val channels = 1
        val bits = 16
        val byteRate = SAMPLE_RATE * channels * bits / 8
        val blockAlign = channels * bits / 8
        val dataSize = data.size
        val h = ByteArray(44)
        fun le(offset: Int, value: Int) {
            h[offset] = (value and 0xFF).toByte()
            h[offset + 1] = ((value shr 8) and 0xFF).toByte()
            h[offset + 2] = ((value shr 16) and 0xFF).toByte()
            h[offset + 3] = ((value shr 24) and 0xFF).toByte()
        }
        fun tag(offset: Int, s: String) {
            for (i in s.indices) h[offset + i] = s[i].code.toByte()
        }
        tag(0, "RIFF"); le(4, 36 + dataSize); tag(8, "WAVE")
        tag(12, "fmt "); le(16, 16); le(20, 1) // 1 = PCM
        le(22, channels); le(24, SAMPLE_RATE); le(28, byteRate); le(32, blockAlign); le(34, bits)
        tag(36, "data"); le(40, dataSize)
        return h + data
    }

    private companion object {
        const val SAMPLE_RATE = 16000 // Whisper's sweet spot
    }
}
