package com.yash.jarvis

import android.Manifest
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.widget.*
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat

class MainActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(40, 80, 40, 40) }
        val key = EditText(this).apply { hint = "Anthropic API key" }
        val btn = Button(this).apply { text = "Save and Start" }
        box.addView(key); box.addView(btn)
        setContentView(box)
        ActivityCompat.requestPermissions(this,
            arrayOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.POST_NOTIFICATIONS), 1)
        btn.setOnClickListener {
            getSharedPreferences("p", Context.MODE_PRIVATE).edit()
                .putString("key", key.text.toString().trim()).apply()
            ContextCompat.startForegroundService(this, Intent(this, VoiceService::class.java))
        }
    }
}
