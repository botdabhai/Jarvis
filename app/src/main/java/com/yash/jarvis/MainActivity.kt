
package com.yash.jarvis

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

class MainActivity : Activity() {

    private lateinit var apiKey: EditText
    private lateinit var status: TextView
    private lateinit var lastCommand: TextView
    private lateinit var startButton: Button

    private val bg = Color.rgb(16, 19, 26)
    private val panel = Color.rgb(30, 35, 45)
    private val green = Color.rgb(80, 220, 155)
    private val white = Color.WHITE
    private val muted = Color.rgb(165, 175, 190)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val prefs = getSharedPreferences("p", MODE_PRIVATE)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(22), dp(28), dp(22), dp(20))
            setBackgroundColor(bg)
        }

        val scroll = ScrollView(this)
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
        }

        val title = TextView(this).apply {
            text = "YASH JARVIS"
            textSize = 27f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(white)
            gravity = Gravity.CENTER
        }
        content.addView(title, matchWrap())

        val subtitle = TextView(this).apply {
            text = "PERSONAL AI ASSISTANT"
            textSize = 12f
            letterSpacing = 0.18f
            setTextColor(green)
            gravity = Gravity.CENTER
        }
        content.addView(subtitle, matchWrap())
        addSpace(content, 34)

        content.addView(section("GEMINI API KEY"), matchWrap())

        apiKey = EditText(this).apply {
            hint = "Paste your Google Gemini API key"
            setHintTextColor(muted)
            setTextColor(white)
            textSize = 14f
            setSingleLine(true)
            inputType = 0x00000081
            setPadding(dp(14), dp(12), dp(14), dp(12))
            setBackgroundColor(panel)
            setText(prefs.getString("key", "") ?: "")
        }
        content.addView(apiKey, matchWrap())
        addSpace(content, 10)

        val saveButton = makeButton("SAVE GEMINI KEY")
        content.addView(saveButton, matchWrap())

        addSpace(content, 28)
        content.addView(section("SYSTEM STATUS"), matchWrap())

        status = TextView(this).apply {
            text = "● READY\nWaiting to start"
            textSize = 15f
            setTextColor(green)
            setPadding(dp(16), dp(18), dp(16), dp(18))
            setBackgroundColor(panel)
        }
        content.addView(status, matchWrap())

        addSpace(content, 18)
        content.addView(section("LAST COMMAND"), matchWrap())

        lastCommand = TextView(this).apply {
            text = "No command received yet"
            textSize = 15f
            setTextColor(white)
            setPadding(dp(16), dp(18), dp(16), dp(18))
            setBackgroundColor(panel)
        }
        content.addView(lastCommand, matchWrap())

        addSpace(content, 24)

        startButton = makeButton("START LISTENING")
        content.addView(startButton, matchWrap())

        addSpace(content, 10)
        val stopButton = makeButton("STOP JARVIS")
        content.addView(stopButton, matchWrap())

        addSpace(content, 22)
        val note = TextView(this).apply {
            text = "Gemini API access and phone-control permissions are required."
            textSize = 12f
            setTextColor(muted)
            gravity = Gravity.CENTER
        }
        content.addView(note, matchWrap())

        scroll.addView(content)
        root.addView(
            scroll,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f
            )
        )
        setContentView(root)

        saveButton.setOnClickListener {
            val key = apiKey.text.toString().trim()

            if (key.isEmpty()) {
                apiKey.error = "Enter your Gemini API key"
                return@setOnClickListener
            }

            prefs.edit().putString("key", key).apply()
            status.text = "● KEY SAVED\nAPI connection not tested yet"
            status.setTextColor(green)
            Toast.makeText(this, "Gemini key saved", Toast.LENGTH_SHORT).show()
        }

        startButton.setOnClickListener {
            val key = apiKey.text.toString().trim()

            if (key.isEmpty()) {
                status.text = "● ERROR\nSave your Gemini API key first"
                status.setTextColor(Color.RED)
                return@setOnClickListener
            }

            prefs.edit().putString("key", key).apply()

            if (checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                != PackageManager.PERMISSION_GRANTED
            ) {
                requestPermissions(
                    arrayOf(Manifest.permission.RECORD_AUDIO), 101
                )
                return@setOnClickListener
            }

            try {
                status.text = "● STARTING\nStarting voice service..."
                status.setTextColor(green)

                startForegroundService(
                    Intent(this, VoiceService::class.java)
                )

                status.text =
                    "● SERVICE START REQUESTED\n" +
                    "Actual listening status is not yet confirmed."

                startButton.text = "SERVICE STARTED"
            } catch (e: Exception) {
                status.text = "● ERROR\n${e.message ?: "Could not start service"}"
                status.setTextColor(Color.RED)
            }
        }

        stopButton.setOnClickListener {
            stopService(Intent(this, VoiceService::class.java))
            status.text = "● STOPPED\nVoice service stop requested"
            status.setTextColor(muted)
            startButton.text = "START LISTENING"
        }
    }

    private fun section(text: String) = TextView(this).apply {
        this.text = text
        textSize = 12f
        letterSpacing = 0.12f
        typeface = Typeface.DEFAULT_BOLD
        setTextColor(muted)
    }

    private fun makeButton(text: String) = Button(this).apply {
        this.text = text
        textSize = 13f
        isAllCaps = false
        setTextColor(white)
        setBackgroundColor(Color.rgb(47, 91, 74))
    }

    private fun matchWrap() = LinearLayout.LayoutParams(
        LinearLayout.LayoutParams.MATCH_PARENT,
        LinearLayout.LayoutParams.WRAP_CONTENT
    )

    private fun addSpace(parent: LinearLayout, height: Int) {
        parent.addView(
            View(this),
            LinearLayout.LayoutParams(1, dp(height))
        )
    }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).toInt()

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(
            requestCode, permissions, grantResults
        )

        if (requestCode == 101) {
            status.text = if (
                grantResults.isNotEmpty() &&
                grantResults[0] == PackageManager.PERMISSION_GRANTED
            ) {
                "● MICROPHONE ALLOWED\nPress Start Listening again"
            } else {
                "● ERROR\nMicrophone permission denied"
            }
            status.setTextColor(
                if (grantResults.isNotEmpty() &&
                    grantResults[0] == PackageManager.PERMISSION_GRANTED
                ) green else Color.RED
            )
        }
    }
}
