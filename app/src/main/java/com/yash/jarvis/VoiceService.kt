
package com.yash.jarvis

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.util.Log
import java.util.Locale
import kotlin.concurrent.thread

class VoiceService : Service() {

    private val handler = Handler(Looper.getMainLooper())
    private var recognizer: SpeechRecognizer? = null
    private var listening = false
    private var stopped = false
    private var busy = false
    private var retryCount = 0

    companion object {
        private const val TAG = "JarvisVoice"
        private const val CHANNEL_ID = "jarvis_voice"
        private const val NOTIFICATION_ID = 1001
    }

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
    }

    override fun onStartCommand(
        intent: Intent?,
        flags: Int,
        startId: Int
    ): Int {
        stopped = false

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
            checkSelfPermission(Manifest.permission.RECORD_AUDIO) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            stopSelf()
            return START_NOT_STICKY
        }

        startForeground(
            NOTIFICATION_ID,
            notification("Starting voice recognition")
        )

        handler.post { startListening() }

        return START_NOT_STICKY
    }

    private fun startListening() {
        if (stopped || listening || busy) return

        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            update("ERROR: Speech recognition unavailable")
            stopSelf()
            return
        }

        try {
            recognizer?.destroy()
            recognizer = SpeechRecognizer.createSpeechRecognizer(this)

            recognizer?.setRecognitionListener(
                object : RecognitionListener {
                    override fun onReadyForSpeech(
                        params: android.os.Bundle?
                    ) {
                        listening = true
                        retryCount = 0
                        update("Listening — say Jarvis")
                    }

                    override fun onBeginningOfSpeech() {
                        update("Speech detected")
                    }

                    override fun onRmsChanged(rmsdB: Float) {}
                    override fun onBufferReceived(buffer: ByteArray?) {}

                    override fun onEndOfSpeech() {
                        listening = false
                        update("Processing speech")
                    }

                    override fun onError(error: Int) {
                        listening = false
                        Log.w(TAG, "Speech error code: $error")

                        if (error == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS) {
                            update("ERROR: Microphone permission denied")
                            stopSelf()
                            return
                        }

                        val message = when (error) {
                            SpeechRecognizer.ERROR_NO_MATCH ->
                                "No speech recognized"
                            SpeechRecognizer.ERROR_SPEECH_TIMEOUT ->
                                "Speech timeout"
                            SpeechRecognizer.ERROR_NETWORK ->
                                "Speech service network error"
                            SpeechRecognizer.ERROR_NETWORK_TIMEOUT ->
                                "Speech service timeout"
                            SpeechRecognizer.ERROR_RECOGNIZER_BUSY ->
                                "Speech recognizer busy"
                            else -> "Speech error code $error"
                        }

                        update("$message — retrying")
                        scheduleRetry()
                    }

                    override fun onResults(results: android.os.Bundle?) {
                        listening = false

                        val words = results?.getStringArrayList(
                            SpeechRecognizer.RESULTS_RECOGNITION
                        )

                        val spoken = words?.firstOrNull()?.trim().orEmpty()

                        if (spoken.isBlank()) {
                            update("No speech recognized")
                            scheduleRetry()
                            return
                        }

                        Log.i(TAG, "Recognized speech: $spoken")

                        if (!spoken.startsWith("jarvis", true)) {
                            update("Heard: $spoken — say Jarvis first")
                            scheduleRetry()
                            return
                        }

                        val command = spoken
                            .replaceFirst(
                                Regex("^jarvis[\\s,.:]*", RegexOption.IGNORE_CASE),
                                ""
                            )
                            .trim()

                        if (command.isBlank()) {
                            update("Heard Jarvis — say your command")
                            scheduleRetry()
                            return
                        }

                        executeCommand(command)
                    }

                    override fun onPartialResults(
                        partialResults: android.os.Bundle?
                    ) {}

                    override fun onEvent(
                        eventType: Int,
                        params: android.os.Bundle?
                    ) {}
                }
            )

            val speechIntent = Intent(
                RecognizerIntent.ACTION_RECOGNIZE_SPEECH
            ).apply {
                putExtra(
                    RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                    RecognizerIntent.LANGUAGE_MODEL_FREE_FORM
                )
                putExtra(
                    RecognizerIntent.EXTRA_LANGUAGE,
                    Locale.getDefault().toLanguageTag()
                )
                putExtra(
                    RecognizerIntent.EXTRA_PARTIAL_RESULTS,
                    false
                )
            }

            recognizer?.startListening(speechIntent)
            listening = true
        } catch (e: Exception) {
            listening = false
            Log.e(TAG, "Could not start recognition", e)
            update("ERROR: ${e.message ?: "Cannot start microphone"}")
            scheduleRetry()
        }
    }

    private fun executeCommand(command: String) {
        busy = true
        update("Executing: $command")

        thread {
            try {
                Agent.run(applicationContext, command)

                handler.post {
                    busy = false
                    update("Command processed")
                    scheduleRetry()
                }
            } catch (e: Exception) {
                Log.e(TAG, "Command execution failed", e)

                handler.post {
                    busy = false
                    update("ERROR: ${e.message ?: "Command failed"}")
                    scheduleRetry()
                }
            }
        }
    }

    private fun scheduleRetry() {
        if (stopped || busy) return

        handler.removeCallbacks(retryRunnable)
        retryCount++

        val delay = minOf(1000L * retryCount, 5000L)

        handler.postDelayed(retryRunnable, delay)
    }

    private val retryRunnable = Runnable {
        if (!stopped && !busy) {
            startListening()
        }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Jarvis Voice Assistant",
                NotificationManager.IMPORTANCE_LOW
            )
            getSystemService(NotificationManager::class.java)
                .createNotificationChannel(channel)
        }
    }

    private fun notification(message: String): Notification {
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, CHANNEL_ID)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
        }

        return builder
            .setContentTitle("Yash Jarvis")
            .setContentText(message.take(200))
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setOngoing(true)
            .build()
    }

    private fun update(message: String) {
        Log.i(TAG, message)

        val manager = getSystemService(
            NOTIFICATION_SERVICE
        ) as NotificationManager

        manager.notify(NOTIFICATION_ID, notification(message))
    }

    override fun onDestroy() {
        stopped = true
        listening = false
        busy = false

        handler.removeCallbacksAndMessages(null)

        recognizer?.cancel()
        recognizer?.destroy()
        recognizer = null

        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
