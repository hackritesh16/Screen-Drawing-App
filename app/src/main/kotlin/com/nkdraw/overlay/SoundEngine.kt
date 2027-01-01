package com.nkdraw.overlay

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.SoundPool
import android.media.ToneGenerator
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.io.File
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/**
 * Plays spoken "Long", "Medium", and "Short" cues.
 * Pre-synthesizes WAV files safely via temp-file rename for low-latency SoundPool playback,
 * with live TextToSpeech and ToneGenerator fallbacks.
 */
class SoundEngine(context: Context) {
    private data class PendingSynthesis(val sound: SoundType, val tmpFile: File, val finalFile: File)

    private val appContext = context.applicationContext
    private val sampleIds = ConcurrentHashMap<SoundType, Int>()
    private val readySamples = ConcurrentHashMap.newKeySet<Int>()
    private val pendingSyntheses = ConcurrentHashMap<String, PendingSynthesis>()

    private val audioAttrs = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_MEDIA)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
        .build()

    private val soundPool: SoundPool = SoundPool.Builder()
        .setMaxStreams(4)
        .setAudioAttributes(audioAttrs)
        .build()
        .apply {
            setOnLoadCompleteListener { _, sampleId, status ->
                if (status == 0) readySamples.add(sampleId)
            }
        }

    @Volatile
    private var ttsReady = false

    @Volatile
    private var released = false

    private var toneGenerator: ToneGenerator? = null
    private var tts: TextToSpeech? = null

    init {
        tts = TextToSpeech(appContext) { status ->
            if (released) return@TextToSpeech
            if (status == TextToSpeech.SUCCESS) {
                val engine = tts ?: return@TextToSpeech
                engine.setAudioAttributes(audioAttrs)
                engine.setSpeechRate(1.08f)
                engine.setPitch(1.0f)
                val langResult = engine.setLanguage(Locale.US)
                if (langResult == TextToSpeech.LANG_MISSING_DATA ||
                    langResult == TextToSpeech.LANG_NOT_SUPPORTED
                ) {
                    val enResult = engine.setLanguage(Locale.ENGLISH)
                    if (enResult == TextToSpeech.LANG_MISSING_DATA ||
                        enResult == TextToSpeech.LANG_NOT_SUPPORTED
                    ) {
                        engine.setLanguage(Locale.getDefault())
                    }
                }
                engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) {}

                    override fun onDone(utteranceId: String?) {
                        if (released || utteranceId == null) return
                        val pending = pendingSyntheses.remove(utteranceId) ?: return
                        if (pending.tmpFile.exists() && pending.tmpFile.length() > MIN_WAV_BYTES) {
                            if (pending.finalFile.exists()) pending.finalFile.delete()
                            val moved = pending.tmpFile.renameTo(pending.finalFile)
                            val target = if (moved) pending.finalFile else pending.tmpFile
                            val id = soundPool.load(target.absolutePath, 1)
                            if (id > 0) sampleIds[pending.sound] = id
                        } else {
                            pending.tmpFile.delete()
                        }
                    }

                    override fun onError(utteranceId: String?, errorCode: Int) {
                        cleanupPending(utteranceId)
                    }

                    @Deprecated("Deprecated in Java")
                    override fun onError(utteranceId: String?) {
                        cleanupPending(utteranceId)
                    }

                    override fun onStop(utteranceId: String?, interrupted: Boolean) {
                        cleanupPending(utteranceId)
                    }
                })
                ttsReady = true
                prewarmSounds(engine)
            }
        }
    }

    private fun cleanupPending(utteranceId: String?) {
        if (utteranceId == null) return
        val pending = pendingSyntheses.remove(utteranceId) ?: return
        pending.tmpFile.delete()
    }

    private fun prewarmSounds(engine: TextToSpeech) {
        val cache = File(appContext.cacheDir, "nk_tts")
        if (!cache.exists()) cache.mkdirs()

        listOf(SoundType.LONG, SoundType.MEDIUM, SoundType.SHORT).forEach { sound ->
            val text = sound.spokenText ?: return@forEach
            val finalFile = File(cache, "nk_${sound.name.lowercase(Locale.US)}.wav")
            if (finalFile.exists() && finalFile.length() > MIN_WAV_BYTES) {
                val id = soundPool.load(finalFile.absolutePath, 1)
                if (id > 0) sampleIds[sound] = id
                return@forEach
            }
            if (finalFile.exists()) finalFile.delete()

            val tmpFile = File(cache, "nk_${sound.name.lowercase(Locale.US)}.wav.tmp")
            if (tmpFile.exists()) tmpFile.delete()

            val utteranceId = "prewarm_${sound.name}"
            pendingSyntheses[utteranceId] = PendingSynthesis(sound, tmpFile, finalFile)
            try {
                val result = engine.synthesizeToFile(text, Bundle(), tmpFile, utteranceId)
                if (result != TextToSpeech.SUCCESS) {
                    cleanupPending(utteranceId)
                }
            } catch (_: Exception) {
                cleanupPending(utteranceId)
            }
        }
    }

    fun play(sound: SoundType) {
        if (released || sound == SoundType.NONE) return
        val text = sound.spokenText ?: return

        val sampleId = sampleIds[sound]
        if (sampleId != null && readySamples.contains(sampleId)) {
            val streamId = soundPool.play(sampleId, 1f, 1f, 1, 0, 1f)
            if (streamId != 0) return
        }

        val engine = tts
        if (ttsReady && engine != null) {
            try {
                val res = engine.speak(
                    text,
                    TextToSpeech.QUEUE_FLUSH,
                    null,
                    "play_${sound.name}_${System.nanoTime()}"
                )
                if (res == TextToSpeech.SUCCESS) return
            } catch (_: Exception) {
                // Fall through to ToneGenerator fallback below.
            }
        }

        playFallbackTone(sound)
    }

    private fun playFallbackTone(sound: SoundType) {
        try {
            val tg = toneGenerator ?: ToneGenerator(AudioManager.STREAM_MUSIC, 85).also {
                toneGenerator = it
            }
            val (tone, duration) = when (sound) {
                SoundType.LONG -> ToneGenerator.TONE_DTMF_1 to 550
                SoundType.MEDIUM -> ToneGenerator.TONE_DTMF_5 to 260
                SoundType.SHORT -> ToneGenerator.TONE_DTMF_9 to 110
                SoundType.NONE -> return
            }
            tg.startTone(tone, duration)
        } catch (_: Exception) {
            // Audio unavailable on device; ignore gracefully.
        }
    }

    fun release() {
        released = true
        ttsReady = false
        pendingSyntheses.clear()
        readySamples.clear()
        sampleIds.clear()
        try {
            tts?.stop()
            tts?.shutdown()
        } catch (_: Exception) {
        }
        tts = null
        try {
            soundPool.release()
        } catch (_: Exception) {
        }
        try {
            toneGenerator?.release()
        } catch (_: Exception) {
        }
        toneGenerator = null
    }

    private companion object {
        const val MIN_WAV_BYTES = 1024L
    }
}
