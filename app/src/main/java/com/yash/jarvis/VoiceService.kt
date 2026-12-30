
package com.yash.jarvis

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

class VoiceService : Service() {

    companion object {
        private const val TAG = "JarvisVoice"
        private const val CHANNEL_ID = "jarvis_voice_channel"
        private const val NOTIFICATION_ID = 101
    }

    private val handler = Handler(Looper.getMainLooper())

    private var recognizer: SpeechRecognizer? = null
    private var listening = false
    private var processing = false
    private var waitingForCommand = false
    private var stopped = false

    private var restartAttempts = 0

    private val restartListener = Runnable {
        if (!stopped && !processing) {
            startListening()
        }
    }

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        startForeground(NOTIFICATION_ID, buildNotification())
    }

    override fun onStartCommand(
        intent: Intent?,
        flags: Int,
        startId: Int
    ): Int {
        if (intent?.action == "STOP") {
            stopSelf()
            return START_NOT_STICKY
        }

        stopped = false

        if (!hasMicrophonePermission()) {
            Log.e(TAG, "Microphone permission missing")
            stopSelf()
            return START_NOT_STICKY
        }

        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            Log.e(TAG, "Speech recognition unavailable")
            stopSelf()
            return START_NOT_STICKY
        }

        if (recognizer == null) {
            createRecognizer()
        }

        startListening()
        return START_NOT_STICKY
    }

    private fun createRecognizer() {
        recognizer?.destroy()

        recognizer = SpeechRecognizer.createSpeechRecognizer(this)

        recognizer?.setRecognitionListener(object : RecognitionListener {

            override fun onReadyForSpeech(params: android.os.Bundle?) {
                listening = true
                restartAttempts = 0
                Log.d(TAG, "Listening")
            }

            override fun onBeginningOfSpeech() {
                Log.d(TAG, "Speech detected")
            }

            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {
                listening = false
            }

            override fun onError(error: Int) {
                listening = false
                Log.w(TAG, "Recognition error: $error")

                if (!stopped && !processing) {
                    scheduleRestart()
                }
            }

            override fun onResults(results: android.os.Bundle?) {
                listening = false

                val matches = results?.getStringArrayList(
                    SpeechRecognizer.RESULTS_RECOGNITION
                )

                val text = matches?.firstOrNull()
                    ?.trim()
                    .orEmpty()

                Log.d(TAG, "Recognized: $text")

                if (text.isNotBlank()) {
                    handleRecognizedSpeech(text)
                } else {
                    scheduleRestart()
                }
            }

            override fun onPartialResults(
                partialResults: android.os.Bundle?
            ) {}

            override fun onEvent(eventType: Int, params: android.os.Bundle?) {}
        })
    }

    private fun startListening() {
        if (stopped || processing || listening) return

        if (!hasMicrophonePermission()) {
            stopSelf()
            return
        }

        handler.removeCallbacks(restartListener)

        try {
            if (recognizer == null) createRecognizer()

            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(
                    RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                    RecognizerIntent.LANGUAGE_MODEL_FREE_FORM
                )
                putExtra(
                    RecognizerIntent.EXTRA_LANGUAGE,
                    Locale.getDefault().toLanguageTag()
                )
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
                putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, false)
            }

            recognizer?.startListening(intent)
        } catch (e: Exception) {
            Log.e(TAG, "Could not start listening", e)
            scheduleRestart()
        }
    }

    private fun handleRecognizedSpeech(text: String) {
        val normalized = text.lowercase(Locale.ROOT)
            .replace(Regex("[^a-z0-9\\s]"), " ")
            .trim()

        if (waitingForCommand) {
            waitingForCommand = false

            if (normalized.isBlank()) {
                scheduleRestart()
                return
            }

            processing = true

            Thread {
                try {
                    Agent.run(applicationContext, text)
                } catch (e: Exception) {
                    Log.e(TAG, "Agent command failed", e)
                } finally {
                    handler.post {
                        processing = false
                        waitingForCommand = false
                        scheduleRestart(700)
                    }
                }
            }.start()

            return
        }

        val wakeIndex = Regex("\\bjarvis\\b")
            .find(normalized)

        if (wakeIndex != null) {
            val command = normalized
                .substring(wakeIndex.range.last + 1)
                .trim()

            if (command.isNotBlank()) {
                processing = true

                Thread {
                    try {
                        Agent.run(applicationContext, command)
                    } catch (e: Exception) {
                        Log.e(TAG, "Agent command failed", e)
                    } finally {
                        handler.post {
                            processing = false
                            waitingForCommand = false
                            scheduleRestart(700)
                        }
                    }
                }.start()
            } else {
                waitingForCommand = true
                scheduleRestart(250)
            }
        } else {
            scheduleRestart()
        }
    }

    private fun scheduleRestart(delay: Long = 500) {
        if (stopped || processing) return

        handler.removeCallbacks(restartListener)

        restartAttempts++
        val safeDelay = if (restartAttempts > 5) 1500L else delay

        handler.postDelayed(restartListener, safeDelay)
    }

    private fun hasMicrophonePermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED
        } else {
            true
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

    private fun buildNotification(): Notification {
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, CHANNEL_ID)
        } else {
            Notification.Builder(this)
        }

        return builder
            .setContentTitle("Jarvis is active")
            .setContentText("Waiting for the wake word")
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setOngoing(true)
            .build()
    }

    override fun onDestroy() {
        stopped = true
        listening = false

        handler.removeCallbacksAndMessages(null)

        try {
            recognizer?.cancel()
            recognizer?.destroy()
        } catch (e: Exception) {
            Log.e(TAG, "Recognizer cleanup failed", e)
        }

        recognizer = null
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
