package app.personalsupervisor.ai

import android.content.Context
import android.media.MediaRecorder
import java.io.File

internal class VoiceRecorder(private val context: Context) {
    private var recorder: MediaRecorder? = null
    private var outputFile: File? = null

    val isRecording: Boolean
        get() = recorder != null

    fun start(): Result<Unit> = runCatching {
        stopAndDiscard()
        val file = File.createTempFile("ha_voice_", ".m4a", context.cacheDir)
        outputFile = file
        val rec = MediaRecorder(context).apply {
            setAudioSource(MediaRecorder.AudioSource.MIC)
            setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            setAudioSamplingRate(16_000)
            setAudioEncodingBitRate(32_000)
            setAudioChannels(1)
            setOutputFile(file.absolutePath)
            prepare()
            start()
        }
        recorder = rec
    }.onFailure {
        stopAndDiscard()
    }

    fun stopAndReadBytes(): ByteArray? {
        val rec = recorder ?: return null
        val file = outputFile
        recorder = null
        outputFile = null
        return try {
            rec.stop()
            rec.release()
            file?.takeIf { it.exists() && it.length() > 0L }?.readBytes()
        } catch (_: Exception) {
            runCatching { rec.release() }
            null
        } finally {
            file?.delete()
        }
    }

    fun stopAndDiscard() {
        val rec = recorder
        val file = outputFile
        recorder = null
        outputFile = null
        if (rec != null) {
            runCatching { rec.stop() }
            runCatching { rec.release() }
        }
        file?.delete()
    }
}
