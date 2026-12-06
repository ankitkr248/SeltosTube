package com.example.seltostube

import android.Manifest
import android.annotation.SuppressLint
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.annotation.RequiresApi
import androidx.car.app.CarContext
import androidx.car.app.CarToast
import androidx.car.app.media.CarAudioRecord
import androidx.car.app.versioning.CarAppApiLevels
import androidx.core.content.ContextCompat
import java.io.IOException
import kotlin.concurrent.thread

/**
 * Voice search from the car screen's mic button.
 *
 * Uses the car's microphone when Android Auto supports it (car app API 5+, Android 13+),
 * otherwise the phone's microphone. The spoken text goes to [onResult].
 */
class VoiceSearch(
    private val carContext: CarContext,
    private val onResult: (String) -> Unit,
) {
    private companion object {
        const val MAX_LISTEN_MS = 8000L
    }

    private val handler = Handler(Looper.getMainLooper())
    private var recognizer: SpeechRecognizer? = null
    @Volatile private var recording = false

    val isListening get() = recognizer != null

    fun start() {
        if (isListening) return
        if (!SpeechRecognizer.isRecognitionAvailable(carContext)) {
            toast("Voice search isn't available on this phone")
            return
        }
        if (ContextCompat.checkSelfPermission(carContext, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
        ) {
            listen()
        } else {
            // Shows a permission prompt on the phone.
            carContext.requestPermissions(listOf(Manifest.permission.RECORD_AUDIO)) { granted, _ ->
                if (Manifest.permission.RECORD_AUDIO in granted) listen()
                else toast("Microphone permission needed for voice search")
            }
        }
    }

    fun stop() {
        handler.removeCallbacksAndMessages(null)
        recording = false
        recognizer?.destroy()
        recognizer = null
    }

    private fun listen() {
        val sr = SpeechRecognizer.createSpeechRecognizer(carContext)
        recognizer = sr
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_WEB_SEARCH)
            .putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)

        val useCarMic = carContext.carAppApiLevel >= CarAppApiLevels.LEVEL_5 &&
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
        if (useCarMic) {
            try {
                streamCarMic(intent)
            } catch (e: Exception) {
                recording = false   // fall back to the phone mic
            }
        }

        sr.setRecognitionListener(object : RecognitionListener {
            override fun onResults(results: Bundle) {
                val text = results.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    ?.firstOrNull()
                stop()
                if (text.isNullOrBlank()) toast("Didn't catch that") else onResult(text)
            }

            override fun onError(error: Int) {
                stop()
                toast("Didn't catch that. Tap the mic and try again.")
            }

            override fun onEndOfSpeech() {
                recording = false
            }

            override fun onReadyForSpeech(params: Bundle?) {}
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onPartialResults(partialResults: Bundle?) {}
            override fun onEvent(eventType: Int, params: Bundle?) {}
        })
        sr.startListening(intent)
        toast("Listening… say what to search")
        // Don't listen forever if the recognizer never hears the end of speech.
        handler.postDelayed({ recording = false; recognizer?.stopListening() }, MAX_LISTEN_MS)
    }

    /** Records from the car mic and feeds the audio to the recognizer through a pipe. */
    @SuppressLint("MissingPermission")   // checked in start()
    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private fun streamCarMic(intent: Intent) {
        val record = CarAudioRecord.create(carContext)
        val (readEnd, writeEnd) = ParcelFileDescriptor.createPipe()
        intent.putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE, readEnd)
            .putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_CHANNEL_COUNT, 1)
            .putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_ENCODING, AudioFormat.ENCODING_PCM_16BIT)
            .putExtra(
                RecognizerIntent.EXTRA_AUDIO_SOURCE_SAMPLING_RATE,
                CarAudioRecord.AUDIO_CONTENT_SAMPLING_RATE
            )
        recording = true
        thread(name = "SeltosTube-mic") {
            val out = ParcelFileDescriptor.AutoCloseOutputStream(writeEnd)
            val buffer = ByteArray(CarAudioRecord.AUDIO_CONTENT_BUFFER_SIZE)
            try {
                record.startRecording()
                while (recording) {
                    val n = record.read(buffer, 0, buffer.size)
                    if (n <= 0) break
                    out.write(buffer, 0, n)
                }
            } catch (_: IOException) {
            } finally {
                try { record.stopRecording() } catch (_: Exception) {}
                try { out.close() } catch (_: IOException) {}
                try { readEnd.close() } catch (_: IOException) {}
            }
        }
    }

    private fun toast(text: String) {
        CarToast.makeText(carContext, text, CarToast.LENGTH_LONG).show()
    }
}
