
package com.yash.jarvis

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import android.content.Context
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import kotlin.concurrent.thread

class MainActivity : Activity() {

    private lateinit var status: TextView
    private lateinit var apiStatus: TextView
    private lateinit var keyInput: EditText
    private lateinit var commandStatus: TextView

    private val prefs by lazy {
        getSharedPreferences("p", Context.MODE_PRIVATE)
    }

    private const val MODEL = "gemini-3.5-flash-lite"

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        window.statusBarColor = Color.rgb(12, 14, 22)
        window.navigationBarColor = Color.rgb(12, 14, 22)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(22), dp(24), dp(22), dp(24))
            setBackgroundColor(Color.rgb(12, 14, 22))
        }

        val scroll = ScrollView(this)
        scroll.addView(root)
        setContentView(scroll)

        val title = text("YASH JARVIS", 28, Color.WHITE, true)
        root.addView(title)
        root.addView(text("PERSONAL AI ASSISTANT", 12, 0xFF8E9AB5.toInt()))

        root.addView(space(24))
        root.addView(text("SYSTEM STATUS", 13, 0xFF8E9AB5.toInt(), true))

        status = text("●  READY", 17, 0xFFFFC857.toInt(), true)
        root.addView(status)
        root.addView(space(12))

        apiStatus = text("API: NOT TESTED", 15, Color.LTGRAY)
        root.addView(apiStatus)

        commandStatus = text("Command: None", 14, Color.LTGRAY)
        root.addView(commandStatus)
        root.addView(space(24))

        root.addView(text("GEMINI API KEY", 13, 0xFF8E9AB5.toInt(), true))
        keyInput = EditText(this).apply {
            hint = "Paste your Gemini API key"
            setSingleLine(true)
            inputType = 129
            setTextColor(Color.WHITE)
            setHintTextColor(0xFF858B9B.toInt())
            setPadding(dp(12), dp(12), dp(12), dp(12))
            setBackgroundColor(0xFF202534.toInt())
            setText(prefs.getString("key", "") ?: "")
        }
        root.addView(keyInput, matchWrap())

        root.addView(space(12))
        root.addView(makeButton("SAVE API KEY") {
            saveKey()
        })

        root.addView(space(10))
        root.addView(makeButton("TEST GEMINI CONNECTION") {
            testApi()
        })

        root.addView(space(24))
        root.addView(text("VOICE CONTROL", 13, 0xFF8E9AB5.toInt(), true))
        root.addView(space(10))

        root.addView(makeButton("START JARVIS") {
            startJarvis()
        })

        root.addView(space(10))
        root.addView(makeButton("STOP JARVIS") {
            stopService(Intent(this, VoiceService::class.java))
            status.text = "●  STOPPED"
            status.setTextColor(0xFFFF7777.toInt())
        })

        root.addView(space(22))
        root.addView(
            text(
                "Test the API before starting voice control. " +
                    "A successful build does not confirm API connectivity.",
                13,
                0xFF9DA6B9.toInt()
            )
        )
    }

    private fun saveKey(): Boolean {
        val key = keyInput.text.toString().trim()

        if (key.isBlank()) {
            apiStatus.text = "API: KEY REQUIRED"
            apiStatus.setTextColor(0xFFFF7777.toInt())
            return false
        }

        prefs.edit().putString("key", key).apply()
        apiStatus.text = "API: KEY SAVED — NOT TESTED"
        apiStatus.setTextColor(0xFFFFC857.toInt())
        hideKeyboard()
        return true
    }

    private fun testApi() {
        if (!saveKey()) return

        val key = prefs.getString("key", "") ?: return

        apiStatus.text = "API: CONNECTING..."
        apiStatus.setTextColor(0xFFFFC857.toInt())

        thread {
            var connection: HttpURLConnection? = null

            try {
                val endpoint =
                    "https://generativelanguage.googleapis.com/v1beta/models/" +
                    "$model:generateContent"

                connection = (URL(endpoint).openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    connectTimeout = 15000
                    readTimeout = 20000
                    doOutput = true
                    setRequestProperty("Content-Type", "application/json")
                    setRequestProperty("x-goog-api-key", key)
                }

                val body = JSONObject()
                    .put(
                        "contents",
                        org.json.JSONArray().put(
                            JSONObject().put(
                                "parts",
                                org.json.JSONArray().put(
                                    JSONObject().put(
                                        "text",
                                        "Reply with exactly: JARVIS_API_OK"
                                    )
                                )
                            )
                        )
                    )
                    .toString()

                connection.outputStream.use {
                    it.write(body.toByteArray(Charsets.UTF_8))
                }

                val code = connection.responseCode
                val stream = if (code in 200..299) {
                    connection.inputStream
                } else {
                    connection.errorStream
                }

                val response = stream?.bufferedReader()?.use { it.readText() }.orEmpty()

                val message = if (code in 200..299) {
                    val json = JSONObject(response)
                    val candidates = json.optJSONArray("candidates")
                    val content = candidates
                        ?.optJSONObject(0)
                        ?.optJSONObject("content")
                    val parts = content?.optJSONArray("parts")
                    val answer = parts
                        ?.optJSONObject(0)
                        ?.optString("text", "")
                        .orEmpty()

                    if (answer.isNotBlank()) {
                        "CONNECTED — Gemini replied"
                    } else {
                        "HTTP $code — Empty or unexpected response"
                    }
                } else {
                    val error = try {
                        JSONObject(response)
                            .optJSONObject("error")
                            ?.optString("message", "Request failed")
                            ?: "Request failed"
                    } catch (_: Exception) {
                        "Request failed"
                    }

                    "HTTP $code — ${error.take(180)}"
                }

                runOnUiThread {
                    apiStatus.text = "API: $message"
                    apiStatus.setTextColor(
                        if (code in 200..299 && message.startsWith("CONNECTED")) {
                            0xFF64E6A1.toInt()
                        } else {
                            0xFFFF7777.toInt()
                        }
                    )
                }
            } catch (e: Exception) {
                runOnUiThread {
                    apiStatus.text =
                        "API ERROR: ${e.message ?: "Connection failed"}"
                    apiStatus.setTextColor(0xFFFF7777.toInt())
                }
            } finally {
                connection?.disconnect()
            }
        }
    }

    private fun startJarvis() {
        if (prefs.getString("key", "").isNullOrBlank()) {
            status.text = "●  SAVE API KEY FIRST"
            status.setTextColor(0xFFFF7777.toInt())
            return
        }

        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO)
            != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(
                arrayOf(Manifest.permission.RECORD_AUDIO),
                100
            )
            return
        }

        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
            != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(
                arrayOf(Manifest.permission.POST_NOTIFICATIONS),
                101
            )
        }

        try {
            val intent = Intent(this, VoiceService::class.java)

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                startForegroundService(intent)
            } else {
                startService(intent)
            }

            status.text = "●  SERVICE START REQUESTED"
            status.setTextColor(0xFFFFC857.toInt())
            commandStatus.text = "Command: Waiting for service"
        } catch (e: Exception) {
            status.text = "●  START ERROR: ${e.message}"
            status.setTextColor(0xFFFF7777.toInt())
        }
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)

        if (requestCode == 100) {
            if (grantResults.isNotEmpty() &&
                grantResults[0] == PackageManager.PERMISSION_GRANTED
            ) {
                startJarvis()
            } else {
                status.text = "●  MICROPHONE PERMISSION DENIED"
                status.setTextColor(0xFFFF7777.toInt())
            }
        }
    }

    private fun hideKeyboard() {
        val manager = getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager
        manager.hideSoftInputFromWindow(keyInput.windowToken, 0)
        keyInput.clearFocus()
    }

    private fun text(
        value: String,
        size: Int,
        color: Int,
        bold: Boolean = false
    ) = TextView(this).apply {
        text = value
        textSize = size.toFloat()
        setTextColor(color)
        if (bold) setTypeface(null, Typeface.BOLD)
        setPadding(0, dp(5), 0, dp(5))
    }

    private fun space(height: Int) = android.view.View(this).apply {
        layoutParams = LinearLayout.LayoutParams(
            1,
            dp(height)
        )
    }

    private fun makeButton(label: String, action: () -> Unit) =
        Button(this).apply {
            text = label
            isAllCaps = false
            setTextColor(Color.WHITE)
            setBackgroundColor(0xFF303B55.toInt())
            setOnClickListener { action() }
            layoutParams = matchWrap()
        }

    private fun matchWrap() = LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT,
        ViewGroup.LayoutParams.WRAP_CONTENT
    )

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).toInt()
}
