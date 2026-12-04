package cloud.dopp.homes.auftraege

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import androidx.core.content.ContextCompat
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.concurrent.thread

/**
 * The microphone of the Aufträge (laib ADR 0038 §4, owner 2026-12-04: the voice stays in the house): 16 kHz,
 * 16 bit, mono PCM into memory — never a file —, at most four minutes; [stopp] gives it as a WAV for the box's
 * Whisper, through Homes. Nothing is kept once it is sent.
 */
class Diktat {

    @Volatile
    private var laeuft = false
    private val puffer = ByteArrayOutputStream()
    private var leser: Thread? = null
    private var record: AudioRecord? = null

    /** Is it recording now? */
    val aktiv: Boolean get() = laeuft

    /** How long it has recorded, in seconds. */
    val sekunden: Int get() = puffer.size() / BYTES_JE_SEKUNDE

    /** Starts; false without the permission or when the microphone does not open. */
    fun start(ctx: Context): Boolean {
        if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) return false
        val min = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        if (min <= 0) return false
        val r = AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, min * 4)
        if (r.state != AudioRecord.STATE_INITIALIZED) {
            r.release()
            return false
        }
        record = r
        puffer.reset()
        laeuft = true
        r.startRecording()
        leser = thread(name = "diktat") { lesen(r, min) }
        return true
    }

    private fun lesen(r: AudioRecord, groesse: Int) {
        val buf = ByteArray(groesse)
        while (laeuft && puffer.size() < MAX_BYTES) {
            val n = r.read(buf, 0, buf.size)
            if (n < 0) break
            puffer.write(buf, 0, n)
        }
        laeuft = false
    }

    /** Stops; the recording as a WAV, or null when nothing was heard. */
    fun stopp(): ByteArray? {
        laeuft = false
        leser?.join(JOIN_MS)
        leser = null
        record?.let { r ->
            if (r.recordingState == AudioRecord.RECORDSTATE_RECORDING) r.stop()
            r.release()
        }
        record = null
        val pcm = puffer.toByteArray()
        puffer.reset()
        return if (pcm.size < BYTES_JE_SEKUNDE / 4) null else wav(pcm, RATE)
    }

    companion object {
        const val RATE = 16000
        private const val BYTES_JE_SEKUNDE = RATE * 2
        private const val MAX_SEKUNDEN = 240
        const val MAX_BYTES = BYTES_JE_SEKUNDE * MAX_SEKUNDEN
        private const val JOIN_MS = 1000L
        private const val KOPF = 44

        /** [pcm] (16 bit, mono, little-endian) with the 44-byte RIFF header Homes and Whisper read. */
        fun wav(pcm: ByteArray, rate: Int): ByteArray {
            val b = ByteBuffer.allocate(KOPF + pcm.size).order(ByteOrder.LITTLE_ENDIAN)
            b.put("RIFF".toByteArray()).putInt(KOPF - 8 + pcm.size).put("WAVE".toByteArray())
            b.put("fmt ".toByteArray()).putInt(16).putShort(1).putShort(1).putInt(rate).putInt(rate * 2).putShort(2).putShort(16)
            b.put("data".toByteArray()).putInt(pcm.size).put(pcm)
            return b.array()
        }
    }
}
