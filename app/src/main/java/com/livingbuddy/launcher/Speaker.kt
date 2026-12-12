package com.livingbuddy.launcher

import android.content.Context
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.util.Locale

/** Android TextToSpeech wrapper. Each buddy has its own pitch/rate; mood tweaks them. */
class Speaker(ctx: Context) {
    private var tts: TextToSpeech? = null
    private var ready = false
    private val main = Handler(Looper.getMainLooper())
    var onTalking: ((String, Boolean) -> Unit)? = null

    init {
        tts = TextToSpeech(ctx.applicationContext) { status -> ready = status == TextToSpeech.SUCCESS }
        tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(id: String?) { id?.let { main.post { onTalking?.invoke(it, true) } } }
            override fun onDone(id: String?) { id?.let { main.post { onTalking?.invoke(it, false) } } }
            @Deprecated("Deprecated in Java")
            override fun onError(id: String?) { id?.let { main.post { onTalking?.invoke(it, false) } } }
        })
    }

    fun speak(text: String, lang: Lang, pitch: Float, rate: Float, volume: Float, buddyId: String) {
        val t = tts ?: return
        if (!ready) return
        val loc = when (lang) {
            Lang.MR -> Locale("mr", "IN")
            Lang.HI -> Locale("hi", "IN")
            Lang.EN -> Locale("en", "IN")
        }
        var r = t.setLanguage(loc)
        if (r == TextToSpeech.LANG_MISSING_DATA || r == TextToSpeech.LANG_NOT_SUPPORTED) {
            // Marathi voice data not installed -> Hindi voice reads Devanagari reasonably
            r = t.setLanguage(Locale("hi", "IN"))
            if (r == TextToSpeech.LANG_MISSING_DATA || r == TextToSpeech.LANG_NOT_SUPPORTED) t.setLanguage(Locale.US)
        }
        t.setPitch(pitch.coerceIn(0.5f, 2f))
        t.setSpeechRate(rate.coerceIn(0.5f, 2f))
        val params = Bundle().apply { putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, volume.coerceIn(0f, 1f)) }
        t.speak(text, TextToSpeech.QUEUE_FLUSH, params, buddyId)
    }

    fun stop() { tts?.stop() }
    fun shutdown() { tts?.stop(); tts?.shutdown() }
}
