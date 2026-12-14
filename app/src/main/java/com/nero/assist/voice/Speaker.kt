package com.nero.assist.voice

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.ToneGenerator
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.suspendCancellableCoroutine
import java.util.Locale
import java.util.UUID
import kotlin.coroutines.resume

/** Voz do Jarvis (TTS do sistema em pt-BR). */
class Speaker(context: Context) {
    private val ready = CompletableDeferred<Boolean>()
    private val tts: TextToSpeech = TextToSpeech(context.applicationContext) { status ->
        ready.complete(status == TextToSpeech.SUCCESS)
    }
    private val tone = runCatching { ToneGenerator(AudioManager.STREAM_MUSIC, 70) }.getOrNull()

    var rate: Float = 1.05f
    var pitch: Float = 0.84f
    var onWord: () -> Unit = {}

    suspend fun speak(text: String) {
        if (text.isBlank() || !ready.await()) return
        configureVoice()
        speakReady(text)
    }

    /** Fala apenas se o mecanismo oferecer voz pt-BR instalada e sem síntese pela rede. */
    suspend fun speakOffline(text: String): Boolean {
        if (text.isBlank() || !ready.await()) return false
        val voice = preferredPortugueseVoice(offlineOnly = true)
            ?: return false
        if (tts.setVoice(voice) != TextToSpeech.SUCCESS) return false
        configureAudioAndProsody()
        speakReady(text)
        return true
    }

    private fun configureVoice() {
        tts.language = Locale("pt", "BR")
        preferredPortugueseVoice(offlineOnly = false)?.let(tts::setVoice)
        configureAudioAndProsody()
    }

    private fun preferredPortugueseVoice(offlineOnly: Boolean): android.speech.tts.Voice? {
        val voices = tts.voices.orEmpty()
            .filter { it.locale.language.equals("pt", ignoreCase = true) }
            .filterNot {
                offlineOnly && (
                    it.features.contains(TextToSpeech.Engine.KEY_FEATURE_NETWORK_SYNTHESIS) ||
                        it.features.contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED)
                    )
            }
        val brazilian = voices.filter { it.locale.country.equals("BR", ignoreCase = true) }
        return brazilian.filter(::isLikelyMasculine).maxByOrNull { it.quality }
            ?: brazilian.maxByOrNull { it.quality }
            ?: voices.filter(::isLikelyMasculine).maxByOrNull { it.quality }
            ?: voices.maxByOrNull { it.quality }
    }

    private fun isLikelyMasculine(voice: android.speech.tts.Voice): Boolean =
        Regex("(^|[_ .-])(male|masculine|masculino|masc)([_ .-]|$)", RegexOption.IGNORE_CASE)
            .containsMatchIn(voice.name)

    private fun configureAudioAndProsody() {
        tts.setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ASSISTANCE_ACCESSIBILITY)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                .build(),
        )
        tts.setSpeechRate(rate.coerceIn(0.5f, 2f))
        tts.setPitch(pitch.coerceIn(0.5f, 2f))
    }

    private suspend fun speakReady(text: String) {
        val id = UUID.randomUUID().toString()
        suspendCancellableCoroutine { cont ->
            tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) {}
                override fun onRangeStart(utteranceId: String?, start: Int, end: Int, frame: Int) { onWord() }
                override fun onDone(utteranceId: String?) { if (utteranceId == id && cont.isActive) cont.resume(Unit) }
                @Deprecated("deprecated") override fun onError(utteranceId: String?) { if (cont.isActive) cont.resume(Unit) }
                override fun onError(utteranceId: String?, errorCode: Int) { if (cont.isActive) cont.resume(Unit) }
            })
            tts.speak(clean(text), TextToSpeech.QUEUE_FLUSH, null, id)
            cont.invokeOnCancellation { tts.stop() }
        }
    }

    fun stop() = tts.stop()

    /** Bip curto indicando "estou ouvindo". */
    fun beep() { tone?.startTone(ToneGenerator.TONE_PROP_BEEP, 120) }

    /** Remove markdown/emoji que o TTS leria em voz alta. */
    private fun clean(t: String) = t.replace(Regex("[*_#`>]+"), "")
        .replace(Regex("[\\p{So}\\p{Cn}]"), "")
        .trim()
}
