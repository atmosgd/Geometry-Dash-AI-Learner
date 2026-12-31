package com.atmo.gdai

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.widget.*
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity

class MainActivity : AppCompatActivity() {

    private lateinit var apiKeyInput: EditText

    private val screenCaptureLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK && result.data != null) {
            val key = apiKeyInput.text.toString().trim()
            getSharedPreferences("gd_ai_prefs", Context.MODE_PRIVATE)
                .edit().putString("api_key", key).apply()

            val serviceIntent = Intent(this, OverlayService::class.java).apply {
                putExtra("API_KEY", key)
                putExtra("RESULT_CODE", result.resultCode)
                putExtra("DATA", result.data)
            }
            startForegroundService(serviceIntent)
            Toast.makeText(this, "AI Overlay Launched! Open Geometry Dash.", Toast.LENGTH_LONG).show()
            moveTaskToBack(true)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#0D0914"))
            setPadding(48, 64, 48, 48)
        }

        val title = TextView(this).apply {
            text = "GD Learning AI Setup"
            textSize = 22f
            setTextColor(Color.parseColor("#B84DFF"))
            setPadding(0, 0, 0, 32)
        }

        val savedKey = getSharedPreferences("gd_ai_prefs", Context.MODE_PRIVATE)
            .getString("api_key", "") ?: ""

        apiKeyInput = EditText(this).apply {
            hint = "Paste Gemini API Key (AIza...)"
            setText(savedKey)
            setHintTextColor(Color.GRAY)
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.parseColor("#1D142B"))
            setPadding(28, 28, 28, 28)
        }

        val overlayBtn = Button(this).apply {
            text = "1. Grant Floating Overlay Permission"
            setBackgroundColor(Color.parseColor("#2A1B3D"))
            setTextColor(Color.WHITE)
            setOnClickListener {
                if (!Settings.canDrawOverlays(this@MainActivity)) {
                    val intent = Intent(
                        Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        Uri.parse("package:$packageName")
                    )
                    startActivity(intent)
                } else {
                    Toast.makeText(this@MainActivity, "Overlay already granted!", Toast.LENGTH_SHORT).show()
                }
            }
        }

        val accessBtn = Button(this).apply {
            text = "2. Enable Accessibility Tap Service"
            setBackgroundColor(Color.parseColor("#2A1B3D"))
            setTextColor(Color.WHITE)
            setOnClickListener {
                startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            }
        }

        val startBtn = Button(this).apply {
            text = "3. Launch Floating AI"
            setBackgroundColor(Color.parseColor("#7B2CBF"))
            setTextColor(Color.WHITE)
            setOnClickListener {
                val key = apiKeyInput.text.toString().trim()
                if (key.isEmpty()) {
                    Toast.makeText(this@MainActivity, "Paste your Gemini API key first!", Toast.LENGTH_SHORT).show()
                    return@setOnClickListener
                }
                if (!Settings.canDrawOverlays(this@MainActivity)) {
                    Toast.makeText(this@MainActivity, "Grant Overlay Permission first!", Toast.LENGTH_SHORT).show()
                    return@setOnClickListener
                }
                if (TapAccessibilityService.instance == null) {
                    Toast.makeText(this@MainActivity, "Enable GD Learning AI in Accessibility first!", Toast.LENGTH_SHORT).show()
                    return@setOnClickListener
                }
                val mgr = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
                screenCaptureLauncher.launch(mgr.createScreenCaptureIntent())
            }
        }

        layout.addView(title)
        layout.addView(apiKeyInput)
        layout.addView(Space(this).apply { minimumHeight = 28 })
        layout.addView(overlayBtn)
        layout.addView(Space(this).apply { minimumHeight = 16 })
        layout.addView(accessBtn)
        layout.addView(Space(this).apply { minimumHeight = 32 })
        layout.addView(startBtn)

        setContentView(layout)
    }
}
