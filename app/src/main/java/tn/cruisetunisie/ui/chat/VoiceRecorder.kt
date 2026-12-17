package tn.cruisetunisie.ui.chat

import android.content.Context
import android.media.MediaRecorder
import android.os.Build
import android.os.SystemClock
import java.io.File
import java.io.IOException

/**
 * Records a voice note with [MediaRecorder] (AAC in an MPEG-4 container, .m4a) into cacheDir/media/voice_<ts>.m4a.
 * The 2-minute limit is enforced by the caller (ChatViewModel ticks [elapsedMs]) so that stop() is always called on
 * a running recorder. The RECORD_AUDIO permission must be granted before [start].
 */
class VoiceRecorder(
    private val context: Context,
    private val clock: () -> Long = SystemClock::elapsedRealtime,
) {

    data class Recording(val file: File, val durationMs: Long)

    private var recorder: MediaRecorder? = null
    private var file: File? = null
    private var startedAt = 0L

    val isRecording: Boolean get() = recorder != null

    /** Starts recording; returns false when the mic can't be opened (busy, no permission, I/O error). */
    fun start(): Boolean {
        if (recorder != null) return true
        val dir = File(context.cacheDir, "media").apply { mkdirs() }
        val out = File(dir, "voice_${System.currentTimeMillis()}.m4a")
        val r = newRecorder()
        return try {
            r.setAudioSource(MediaRecorder.AudioSource.MIC)
            r.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            r.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            r.setAudioChannels(1)
            r.setAudioSamplingRate(SAMPLE_RATE)
            r.setAudioEncodingBitRate(BIT_RATE)
            r.setOutputFile(out.absolutePath)
            r.prepare()
            r.start()
            recorder = r
            file = out
            startedAt = clock()
            true
        } catch (_: IOException) {
            abort(r, out)
        } catch (_: RuntimeException) {
            // IllegalStateException, SecurityException or a mic already in use.
            abort(r, out)
        }
    }

    fun elapsedMs(): Long = if (recorder == null) 0L else clock() - startedAt

    /** Stops and returns the file, or null when nothing usable was recorded (stop() fails on very short takes). */
    fun stop(): Recording? {
        val r = recorder ?: return null
        val out = file
        val duration = elapsedMs()
        recorder = null
        file = null
        val ok = try {
            r.stop()
            true
        } catch (_: RuntimeException) {
            false
        } finally {
            r.release()
        }
        if (!ok || out == null || !out.exists()) {
            out?.delete()
            return null
        }
        return Recording(out, duration)
    }

    /** Stops and deletes the current take. */
    fun cancel() {
        val r = recorder ?: return
        val out = file
        recorder = null
        file = null
        try {
            r.stop()
        } catch (_: RuntimeException) {
            // Nothing was written: the file is deleted below anyway.
        } finally {
            r.release()
        }
        out?.delete()
    }

    private fun abort(r: MediaRecorder, out: File): Boolean {
        r.release()
        out.delete()
        return false
    }

    private fun newRecorder(): MediaRecorder =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            MediaRecorder(context)
        } else {
            @Suppress("DEPRECATION") // The Context constructor only exists from API 31 (minSdk is 26).
            MediaRecorder()
        }

    private companion object {
        const val SAMPLE_RATE = 44_100
        const val BIT_RATE = 64_000
    }
}
