
package com.yash.jarvis

import android.content.Context
import android.media.AudioManager
import android.view.KeyEvent
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

object Agent {

    private const val MODEL = "gemini-2.5-flash"

    private const val API_URL =
        "https://generativelanguage.googleapis.com/v1beta/models/$MODEL:generateContent"

    private const val SYSTEM = """
You control an Android phone for the user.
You receive a spoken command, completed actions, and the current screen text.
Reply with exactly one JSON object and no extra text.

Supported actions:
{"a":"open_app","name":"WhatsApp"}
{"a":"tap","text":"visible text of a button"}
{"a":"type","text":"words to type in the focused input"}
{"a":"enter"}
{"a":"scroll","dir":"down"}
{"a":"scroll","dir":"up"}
{"a":"back"}
{"a":"home"}
{"a":"alarm","hour":7,"minute":30,"label":"wake up"}
{"a":"volume","dir":"up"}
{"a":"volume","dir":"down"}
{"a":"media","cmd":"play"}
{"a":"media","cmd":"pause"}
{"a":"media","cmd":"next"}
{"a":"media","cmd":"previous"}
{"a":"done","say":"short summary"}

Understand Hindi, English and Hinglish.
Choose the fewest steps necessary.
Use only supported actions.
Never send messages, make payments, or delete anything unless
the user clearly requested it.
When finished, return a done action.
"""

    fun run(ctx: Context, command: String) {
        val key = ctx.getSharedPreferences("p", Context.MODE_PRIVATE)
            .getString("key", "")
            ?.trim()
            .orEmpty()

        if (key.isBlank() || command.isBlank()) {
            return
        }

        Thread {
            try {
                val log = StringBuilder()

                for (step in 1..15) {
                    val service = ControlService.i ?: return@Thread
                    val screen = service.dump()

                    val prompt = """
Command: $command

Completed actions:
$log

Current screen:
$screen

Choose the next action as JSON.
""".trimIndent()

                    val reply = ask(key, prompt) ?: return@Thread
                    val action = parseAction(reply) ?: return@Thread

                    val name = action.optString("a")

                    if (name == "done") {
                        return@Thread
                    }

                    val success = execute(ctx, service, name, action)

                    log.append("$step. $action -> ")
                        .append(if (success) "ok" else "failed")
                        .append('\n')

                    Thread.sleep(1000L)
                }
            } catch (_: Exception) {
                // Prevent an uncaught exception from crashing this worker.
            }
        }.start()
    }

    private fun execute(
        ctx: Context,
        service: ControlService,
        action: String,
        data: JSONObject
    ): Boolean {
        val audio = ctx.getSystemService(Context.AUDIO_SERVICE)
            as AudioManager

        return try {
            when (action) {
                "open_app" ->
                    service.openApp(data.optString("name"))

                "tap" ->
                    service.tap(data.optString("text"))

                "type" ->
                    service.type(data.optString("text"))

                "enter" ->
                    service.enter()

                "scroll" ->
                    service.scroll(data.optString("dir") == "down")

                "back" ->
                    service.back()

                "home" ->
                    service.home()

                "alarm" ->
                    service.alarm(
                        data.optInt("hour"),
                        data.optInt("minute"),
                        data.optString("label")
                    )

                "volume" -> {
                    val direction =
                        if (data.optString("dir") == "up") {
                            AudioManager.ADJUST_RAISE
                        } else {
                            AudioManager.ADJUST_LOWER
                        }

                    audio.adjustStreamVolume(
                        AudioManager.STREAM_MUSIC,
                        direction,
                        AudioManager.FLAG_SHOW_UI
                    )
                    true
                }

                "media" -> {
                    val code = when (data.optString("cmd")) {
                        "play" -> KeyEvent.KEYCODE_MEDIA_PLAY
                        "pause" -> KeyEvent.KEYCODE_MEDIA_PAUSE
                        "next" -> KeyEvent.KEYCODE_MEDIA_NEXT
                        "previous" -> KeyEvent.KEYCODE_MEDIA_PREVIOUS
                        else -> return false
                    }

                    audio.dispatchMediaKeyEvent(
                        KeyEvent(KeyEvent.ACTION_DOWN, code)
                    )
                    audio.dispatchMediaKeyEvent(
                        KeyEvent(KeyEvent.ACTION_UP, code)
                    )
                    true
                }

                else -> false
            }
        } catch (_: Exception) {
            false
        }
    }

    private fun ask(key: String, prompt: String): String? {
        var connection: HttpURLConnection? = null

        return try {
            val requestBody = JSONObject()
                .put(
                    "systemInstruction",
                    JSONObject().put(
                        "parts",
                        JSONArray().put(
                            JSONObject().put("text", SYSTEM)
                        )
                    )
                )
                .put(
                    "contents",
                    JSONArray().put(
                        JSONObject()
                            .put("role", "user")
                            .put(
                                "parts",
                                JSONArray().put(
                                    JSONObject().put("text", prompt)
                                )
                            )
                    )
                )
                .put(
                    "generationConfig",
                    JSONObject()
                        .put("responseMimeType", "application/json")
                        .put("temperature", 0.2)
                        .put("maxOutputTokens", 300)
                )

            connection = URL("$API_URL?key=$key")
                .openConnection() as HttpURLConnection

            connection.requestMethod = "POST"
            connection.connectTimeout = 15000
            connection.readTimeout = 30000
            connection.doOutput = true

            connection.setRequestProperty(
                "Content-Type",
                "application/json; charset=UTF-8"
            )

            connection.outputStream.use { output ->
                output.write(requestBody.toString().toByteArray(Charsets.UTF_8))
            }

            val status = connection.responseCode

            val stream = if (status in 200..299) {
                connection.inputStream
            } else {
                connection.errorStream
            } ?: return null

            val responseText = stream.bufferedReader().use {
                it.readText()
            }

            if (status !in 200..299) {
                return null
            }

            val response = JSONObject(responseText)
            val candidates = response.optJSONArray("candidates")
                ?: return null

            val parts = candidates.optJSONObject(0)
                ?.optJSONObject("content")
                ?.optJSONArray("parts")
                ?: return null

            parts.optJSONObject(0)?.optString("text")
                ?.takeIf { it.isNotBlank() && it != "null" }

        } catch (_: Exception) {
            null
        } finally {
            connection?.disconnect()
        }
    }

    private fun parseAction(reply: String): JSONObject? {
        return try {
            val start = reply.indexOf('{')
            val end = reply.lastIndexOf('}')

            if (start < 0 || end <= start) {
                null
            } else {
                JSONObject(reply.substring(start, end + 1))
            }
        } catch (_: Exception) {
            null
        }
    }
}
