
package com.yash.jarvis

import android.content.Context
import android.os.Handler
import android.os.Looper
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

object Agent {

    private const val MODEL = "gemini-3.5-flash-lite"
    private const val BASE_URL =
        "https://generativelanguage.googleapis.com/v1beta/models/"

    fun run(ctx: Context, command: String) {
        val key = ctx.getSharedPreferences("p", Context.MODE_PRIVATE)
            .getString("key", "").orEmpty()

        require(key.isNotBlank()) { "Gemini API key is missing" }

        val service = ControlService.i
            ?: throw IllegalStateException(
                "Accessibility service is not enabled"
            )

        val screen = service.dump()

        val prompt = """
            You control an Android phone through accessibility actions.
            Return exactly one JSON object and no markdown.
            Use this schema:
            {"action":"open_app","value":"YouTube"}
            {"action":"tap","value":"Settings"}
            {"action":"type","value":"hello"}
            {"action":"enter"}
            {"action":"scroll","value":"down"}
            {"action":"back"}
            {"action":"home"}
            {"action":"alarm","hour":7,"minute":0,"value":"Wake up"}
            {"action":"done","value":"short result"}
            
            Allowed actions: open_app, tap, type, enter, scroll,
            back, home, alarm, done.
            Use only one action per response.
            If the task is complete, return done.
            If the screen doesn't contain enough information, return
            done with a brief explanation.
            
            User command: $command
            Current screen:
            $screen
        """.trimIndent()

        val response = request(key, prompt)
        val action = JSONObject(response)
        val name = action.optString("action", "done")
        val value = action.optString("value", "")

        when (name) {
            "open_app" -> check(service.openApp(value)) {
                "Could not open app: $value"
            }

            "tap" -> check(service.tap(value)) {
                "Could not tap: $value"
            }

            "type" -> check(service.type(value)) {
                "Could not enter text"
            }

            "enter" -> check(service.enter()) {
                "Could not press Enter"
            }

            "scroll" -> check(
                service.scroll(value.equals("down", true))
            ) {
                "Could not scroll"
            }

            "back" -> check(service.back()) {
                "Back action failed"
            }

            "home" -> check(service.home()) {
                "Home action failed"
            }

            "alarm" -> {
                val hour = action.optInt("hour", -1)
                val minute = action.optInt("minute", -1)

                require(hour in 0..23 && minute in 0..59) {
                    "Invalid alarm time"
                }

                check(service.alarm(hour, minute, value)) {
                    "Could not create alarm"
                }
            }

            "done" -> {
                android.util.Log.i("JarvisAgent", value)
            }

            else -> throw IllegalArgumentException(
                "Unknown action returned by Gemini: $name"
            )
        }
    }

    private fun check(ok: Boolean, error: () -> String) {
        if (!ok) throw IllegalStateException(error())
    }

    private fun request(key: String, prompt: String): String {
        var connection: HttpURLConnection? = null

        try {
            val url = URL("$BASE_URL$MODEL:generateContent")
            connection = url.openConnection() as HttpURLConnection

            connection.requestMethod = "POST"
            connection.connectTimeout = 15000
            connection.readTimeout = 30000
            connection.doOutput = true

            connection.setRequestProperty(
                "Content-Type",
                "application/json"
            )
            connection.setRequestProperty(
                "x-goog-api-key",
                key
            )

            val body = JSONObject()
                .put(
                    "contents",
                    org.json.JSONArray().put(
                        JSONObject().put(
                            "parts",
                            org.json.JSONArray().put(
                                JSONObject().put("text", prompt)
                            )
                        )
                    )
                )
                .put(
                    "generationConfig",
                    JSONObject()
                        .put("temperature", 0.1)
                        .put("responseMimeType", "application/json")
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

            val text = stream?.bufferedReader()?.use {
                it.readText()
            }.orEmpty()

            if (code !in 200..299) {
                throw IllegalStateException(
                    "Gemini HTTP $code: ${extractError(text)}"
                )
            }

            val json = JSONObject(text)
            val candidates = json.optJSONArray("candidates")
                ?: throw IllegalStateException(
                    "Gemini returned no candidates"
                )

            val parts = candidates.optJSONObject(0)
                ?.optJSONObject("content")
                ?.optJSONArray("parts")
                ?: throw IllegalStateException(
                    "Gemini returned no content"
                )

            val answer = parts.optJSONObject(0)
                ?.optString("text", "")
                .orEmpty()
                .trim()

            if (answer.isBlank()) {
                throw IllegalStateException("Gemini returned empty text")
            }

            return answer
        } finally {
            connection?.disconnect()
        }
    }

    private fun extractError(response: String): String {
        return try {
            JSONObject(response)
                .optJSONObject("error")
                ?.optString("message", "Request failed")
                ?: "Request failed"
        } catch (_: Exception) {
            "Request failed"
        }
    }
}
