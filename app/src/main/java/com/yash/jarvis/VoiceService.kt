
package com.yash.jarvis

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.content.Context
import android.util.Log

class VoiceService : Service() {

    private var recognizer: SpeechRecognizer? = null
    private val handler = Handler(Looper.getMainLooper())
    private var listening = false
    private var restarting = false

    companion object {
        private const val CHANNEL_ID = "jarvis_voice"
        private const val NOTIFICATION_ID = 1001
        private const val TAG = "JarvisVoice"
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
        startForeground(
            NOTIFICATION_ID,
            buildNotification("Jarvis is starting")
        )

        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            updateNotification("Speech recognition unavailable")
            stopSelf()
            return START_NOT_STICKY
        }

        handler.post {
            startListening()
        }

        return START_STICKY
    }

    private fun startListening() {
        if (listening || restarting) return

        if (checkSelfPermission(
                android.Manifest.permission.RECORD_AUDIO
            ) != android.content.pm.PackageManager.PERMISSION_GRANTED
        ) {
            updateNotification("Microphone permission required")
            stopSelf()
            return
        }

        try {
            recognizer?.destroy()

            recognizer = SpeechRecognizer.createSpeechRecognizer(this)

            recognizer?.setRecognitionListener(
                object : RecognitionListener {

                    override fun onReadyForSpeech(params: android.os.Bundle?) {
                        listening = true
                        restarting = false
                        updateNotification("Listening for Jarvis")
                    }

                    override fun onBeginningOfSpeech() {
                        updateNotification("Speech detected")
                    }

                    override fun onRmsChanged(rmsdB: Float) {}

                    override fun onBufferReceived(buffer: ByteArray?) {}

                    override fun onEndOfSpeech() {
                        listening = false
                        updateNotification("Processing speech")
                    }

                    override fun onError(error: Int) {
                        listening = false
                        scheduleRestart()
                    }

                    override fun onResults(results: android.os.Bundle?) {
                        listening = false

                        val matches = results?.getStringArrayList(
                            SpeechRecognizer.RESULTS_RECOGNITION
                        )

                        val command = matches?.firstOrNull()?.trim()

                        if (!command.isNullOrBlank()) {
                            Log.d(TAG, "Recognized: $command")
                            handleCommand(command)
                        } else {
                            scheduleRestart()
                        }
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

            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(
                    RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                    RecognizerIntent.LANGUAGE_MODEL_FREE_FORM
                )
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, "en-IN")
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false)
            }

            listening = true
            recognizer?.startListening(intent)

        } catch (e: Exception) {
            listening = false
            Log.e(TAG, "Listening failed", e)
            scheduleRestart()
        }
    }

    private fun handleCommand(command: String) {
        val normalized = command.lowercase()

        if (!normalized.startsWith("jarvis")) {
            updateNotification("Say Jarvis followed by a command")
            scheduleRestart()
            return
        }

        val actualCommand = command.substringAfter(
            "jarvis",
            ""
        ).trim()

        if (actualCommand.isBlank()) {
            updateNotification("Jarvis heard you. Say a command.")
            scheduleRestart()
            return
        }

        updateNotification("Executing: $actualCommand")

        Thread {
            try {
                Agent.run(applicationContext, actualCommand)
                handler.post {
                    updateNotification("Command completed")
                    scheduleRestart()
                }
            } catch (e: Exception) {
                Log.e(TAG, "Command failed", e)
                handler.post {
                    updateNotification("Command failed: check logs")
                    scheduleRestart()
                }
            }
        }.start()
    }

    private fun scheduleRestart() {
        if (restarting) return

        restarting = true
        listening = false

        handler.removeCallbacksAndMessages(null)

        handler.postDelayed({
            restarting = false
            startListening()
        }, 1200)
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Jarvis Voice Assistant",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Jarvis voice listening status"
            }

            getSystemService(NotificationManager::class.java)
                .createNotificationChannel(channel)
        }
    }

    private fun buildNotification(message: String): Notification {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, CHANNEL_ID)
                .setContentTitle("YASH JARVIS")
                .setContentText(message)
                .setSmallIcon(android.R.drawable.ic_btn_speak_now)
                .setOngoing(true)
                .build()
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
                .setContentTitle("YASH JARVIS")
                .setContentText(message)
                .setSmallIcon(android.R.drawable.ic_btn_speak_now)
                .setOngoing(true)
                .build()
        }
    }

    private fun updateNotification(message: String) {
        val manager =
            getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        manager.notify(
            NOTIFICATION_ID,
            buildNotification(message)
        )
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        listening = false
        restarting = false

        recognizer?.cancel()
        recognizer?.destroy()
        recognizer = null

        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
