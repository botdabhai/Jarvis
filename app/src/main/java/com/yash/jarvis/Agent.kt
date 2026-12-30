package com.yash.jarvis

import android.content.Context
import android.media.AudioManager
import android.view.KeyEvent
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

object Agent {
    private const val MODEL = "claude-sonnet-4-5"

    private const val SYSTEM = """You control an Android phone for the user. You get his spoken command, 
what you did so far, and the current screen as text. Reply with ONE JSON object only, no other text.
Actions:
{"a":"open_app","name":"WhatsApp"}
{"a":"tap","text":"visible text of a button"}
{"a":"type","text":"words to type in the focused input"}
{"a":"enter"}
{"a":"scroll","dir":"down" or "up"}
{"a":"back"}  {"a":"home"}
{"a":"alarm","hour":7,"minute":30,"label":"wake up"}
{"a":"volume","dir":"up" or "down"}
{"a":"media","cmd":"play" or "pause" or "next" or "previous"}
{"a":"done","say":"short summary"}
The user speaks Hindi, English or a mix. Take the fewest steps. Never send a message, pay, or delete 
unless the user clearly asked. When the task is finished reply with done."""

    fun run(ctx: Context, command: String) {
        val key = ctx.getSharedPreferences("p", Context.MODE_PRIVATE).getString("key", "") ?: return
        Thread {
            val log = StringBuilder()
            for (step in 1..15) {
                val svc = ControlService.i ?: return@Thread
                val screen = svc.dump()
                val prompt = "Command: $command\nDone so far:\n$log\nScreen:\n$screen"
                val reply = ask(key, prompt) ?: return@Thread
                val act = try {
                    JSONObject(reply.substring(reply.indexOf('{'), reply.lastIndexOf('}') + 1))
                } catch (e: Exception) { return@Thread }
                val a = act.optString("a")
                if (a == "done") return@Thread
                val ok = exec(ctx, svc, a, act)
                log.append("$step. $act -> ${if (ok) "ok" else "failed"}\n")
                Thread.sleep(1200)
            }
        }.start()
    }

    private fun exec(ctx: Context, s: ControlService, a: String, j: JSONObject): Boolean {
        val audio = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        return when (a) {
            "open_app" -> s.openApp(j.optString("name"))
            "tap" -> s.tap(j.optString("text"))
            "type" -> s.type(j.optString("text"))
            "enter" -> s.enter()
            "scroll" -> s.scroll(j.optString("dir") == "down")
            "back" -> s.back()
            "home" -> s.home()
            "alarm" -> s.alarm(j.optInt("hour"), j.optInt("minute"), j.optString("label"))
            "volume" -> {
                audio.adjustStreamVolume(AudioManager.STREAM_MUSIC,
                    if (j.optString("dir") == "up") AudioManager.ADJUST_RAISE else AudioManager.ADJUST_LOWER,
                    AudioManager.FLAG_SHOW_UI)
                true
            }
            "media" -> {
                val code = when (j.optString("cmd")) {
                    "play" -> KeyEvent.KEYCODE_MEDIA_PLAY
                    "pause" -> KeyEvent.KEYCODE_MEDIA_PAUSE
                    "next" -> KeyEvent.KEYCODE_MEDIA_NEXT
                    else -> KeyEvent.KEYCODE_MEDIA_PREVIOUS
                }
                audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code))
                audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code))
                true
            }
            else -> false
        }
    }

    private fun ask(key: String, prompt: String): String? {
        return try {
            val body = JSONObject()
                .put("model", MODEL)
                .put("max_tokens", 300)
                .put("system", SYSTEM)
                .put("messages", JSONArray().put(JSONObject().put("role", "user").put("content", prompt)))
            val c = URL("https://api.anthropic.com/v1/messages").openConnection() as HttpURLConnection
            c.requestMethod = "POST"
            c.setRequestProperty("x-api-key", key)
            c.setRequestProperty("anthropic-version", "2023-06-01")
            c.setRequestProperty("content-type", "application/json")
            c.doOutput = true
            c.outputStream.write(body.toString().toByteArray())
            val res = c.inputStream.bufferedReader().readText()
            JSONObject(res).getJSONArray("content").getJSONObject(0).getString("text")
        } catch (e: Exception) { null }
    }
}
