package dev.nullsect0r.blindspot.nav

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Bundle
import android.os.VibrationEffect
import android.os.VibratorManager
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.util.Locale

/**
 * Spoken guidance and camera alerts with the phone's own TTS engine (RHVoice or eSpeak NG on
 * de-Googled phones), ducking music; a chime and a haptic for alerts. [available] is false when
 * no engine is installed (the UI then links RHVoice on F-Droid; visual guidance continues).
 */
class Voice(private val ctx: Context) {
    private var tts: TextToSpeech? = null
    var available = false; private set
    var volume = 1f
    private val am = ctx.getSystemService(AudioManager::class.java)
    private val attrs = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()
    private val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK).setAudioAttributes(attrs).build()

    fun init(onReady: (Boolean) -> Unit = {}, engine: String? = null) {
        val listener = TextToSpeech.OnInitListener { status ->
            // onInit can run before the constructor has returned, so don't read `tts` here for the verdict.
            available = status == TextToSpeech.SUCCESS
            android.util.Log.i("Voice", "TTS init status=$status")
            if (available) android.os.Handler(android.os.Looper.getMainLooper()).post {
                tts?.setAudioAttributes(attrs)
                val r = tts?.setLanguage(Locale.getDefault())
                if (r == TextToSpeech.LANG_MISSING_DATA || r == TextToSpeech.LANG_NOT_SUPPORTED) tts?.setLanguage(Locale.US)
                tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(id: String?) {}
                    override fun onDone(id: String?) { am.abandonAudioFocusRequest(focus) }
                    @Deprecated("Deprecated in Java") override fun onError(id: String?) { am.abandonAudioFocusRequest(focus) }
                })
            }
            onReady(available)
        }
        // No default engine chosen (common on de-Googled phones): use the first installed one.
        val chosen = engine ?: android.provider.Settings.Secure.getString(ctx.contentResolver, "tts_default_synth")?.takeIf { it.isNotBlank() }
            ?: ctx.packageManager.queryIntentServices(android.content.Intent(TextToSpeech.Engine.INTENT_ACTION_TTS_SERVICE), 0).firstOrNull()?.serviceInfo?.packageName
        tts = if (chosen == null) TextToSpeech(ctx, listener) else TextToSpeech(ctx, listener, chosen)
    }

    fun speak(text: String, urgent: Boolean = false) {
        val t = tts ?: return
        if (!available) return
        am.requestAudioFocus(focus)
        val params = Bundle().apply { putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, volume) }
        t.speak(text, if (urgent) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD, params, text.hashCode().toString())
    }

    fun chime(sound: String) {
        if (sound == "none") return
        runCatching {
            val tg = ToneGenerator(AudioManager.STREAM_NOTIFICATION, (volume * 100).toInt().coerceIn(10, 100))
            tg.startTone(if (sound == "beep") ToneGenerator.TONE_PROP_BEEP2 else ToneGenerator.TONE_PROP_ACK, 250)
        }
    }

    fun haptic(strong: Boolean = false) = runCatching {
        val v = if (android.os.Build.VERSION.SDK_INT >= 31) ctx.getSystemService(VibratorManager::class.java).defaultVibrator
        else @Suppress("DEPRECATION") ctx.getSystemService(android.os.Vibrator::class.java)
        v.vibrate(if (strong) VibrationEffect.createWaveform(longArrayOf(0, 80, 80, 80), -1) else VibrationEffect.createPredefined(VibrationEffect.EFFECT_CLICK))
    }

    fun shutdown() { tts?.shutdown(); tts = null }
}
