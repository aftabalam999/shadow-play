package org.navgurukul.shadowplay

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer

/**
 * Listens to a player for the whole scene with the phone's own speech recogniser and hands back the words.
 * The recogniser stops by itself at every pause, so it is started again until the scene is over
 * and the pieces are joined.
 */
class Listener(private val context: Context) {
    private val main = Handler(Looper.getMainLooper())
    private var recognizer: SpeechRecognizer? = null
    private var running = false
    private var busy = false
    private var worked = false
    private var restarts = 0
    private val heard = StringBuilder()
    private var partial = ""
    private var onDone: ((String?) -> Unit)? = null

    val available: Boolean get() = SpeechRecognizer.isRecognitionAvailable(context)

    /** Starts listening and keeps listening until [finish]. */
    fun start() {
        cancel()
        if (!available) return
        heard.clear(); partial = ""; worked = false; restarts = 0; running = true
        val r = SpeechRecognizer.createSpeechRecognizer(context)
        recognizer = r
        r.setRecognitionListener(object : RecognitionListener {
            override fun onResults(results: Bundle?) {
                worked = true
                keep(results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull())
                next()
            }
            override fun onError(error: Int) {
                // "No match" and "speech timeout" mean the phone listened and the player said nothing it could read.
                if (error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT) worked = true
                keep(partial)
                next()
            }
            override fun onPartialResults(partialResults: Bundle?) {
                partial = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
            }
            override fun onReadyForSpeech(params: Bundle?) { worked = true }
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {}
            override fun onEvent(eventType: Int, params: Bundle?) {}
        })
        listenOnce()
    }

    /**
     * Stops listening. [onHeard] gets everything the player said, "" when the phone listened and
     * heard no words, or null when the phone could not listen at all.
     */
    fun finish(onHeard: (String?) -> Unit) {
        if (recognizer == null) { onHeard(null); return }
        running = false
        onDone = onHeard
        if (busy) {
            recognizer?.stopListening()
            // The last words can take a moment to come back; do not wait for them for ever.
            main.postDelayed({ deliver() }, 2500)
        } else deliver()
    }

    fun cancel() {
        main.removeCallbacksAndMessages(null)
        running = false; busy = false; onDone = null
        recognizer?.let { it.cancel(); it.destroy() }
        recognizer = null
    }

    private fun keep(text: String?) {
        if (!text.isNullOrBlank()) heard.append(text.trim()).append(' ')
        partial = ""
    }

    private fun next() {
        busy = false
        if (!running) { deliver(); return }
        // A phone whose recogniser keeps failing must not be asked again and again without end.
        if (++restarts > 40) return
        main.postDelayed({ if (running) listenOnce() }, 150)
    }

    private fun listenOnce() {
        val r = recognizer ?: return
        busy = true
        r.startListening(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "en-IN")
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 3000L)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 3000L)
        })
    }

    private fun deliver() {
        val done = onDone ?: return
        keep(partial)
        val text = heard.toString().trim()
        val result = if (text.isEmpty() && !worked) null else text
        cancel()
        done(result)
    }
}
