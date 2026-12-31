package com.atmo.gdai

import android.app.*
import android.content.Context
import android.content.Intent
import android.graphics.*
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.*
import android.util.Base64
import android.util.DisplayMetrics
import android.view.*
import android.widget.*
import kotlinx.coroutines.*
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

class OverlayService : Service() {

    private lateinit var windowManager: WindowManager
    private lateinit var overlayView: LinearLayout
    private lateinit var chatLogView: TextView
    private lateinit var chatScroll: ScrollView
    private lateinit var inputBox: EditText
    private lateinit var statusDot: TextView

    private var mediaProjection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null

    private var screenWidth = 720
    private var screenHeight = 1280
    private var screenDensity = 320

    private val scope = CoroutineScope(Dispatchers.Main + SupervisorJob())
    private var isPaused = false
    private var isMinimized = false
    private var apiKey = ""
    private var lastUserMessage = ""

    private lateinit var memoryFile: File

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        memoryFile = File(filesDir, "ai_brain_memory.txt")
        if (!memoryFile.exists()) {
            memoryFile.writeText("No lessons learned yet. I know nothing about this app or game.")
        }
        createNotificationChannel()
        startForeground(101, buildNotification())
        setupOverlay()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        apiKey = intent?.getStringExtra("API_KEY") ?: ""
        val resultCode = intent?.getIntExtra("RESULT_CODE", Activity.RESULT_CANCELED) ?: Activity.RESULT_CANCELED
        @Suppress("DEPRECATION")
        val data: Intent? = intent?.getParcelableExtra("DATA")

        if (resultCode == Activity.RESULT_OK && data != null) {
            val mgr = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            mediaProjection = mgr.getMediaProjection(resultCode, data)
            setupVirtualDisplay()
            startAiLoop()
        }
        return START_NOT_STICKY
    }

    private fun setupVirtualDisplay() {
        val wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val metrics = DisplayMetrics()
        @Suppress("DEPRECATION")
        wm.defaultDisplay.getRealMetrics(metrics)
        screenWidth = metrics.widthPixels
        screenHeight = metrics.heightPixels
        screenDensity = metrics.densityDpi

        imageReader = ImageReader.newInstance(screenWidth, screenHeight, PixelFormat.RGBA_8888, 2)
        virtualDisplay = mediaProjection?.createVirtualDisplay(
            "GDAICapture",
            screenWidth,
            screenHeight,
            screenDensity,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            imageReader?.surface,
            null,
            null
        )
    }

    private fun setupOverlay() {
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager

        val params = WindowManager.LayoutParams(
            760,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = 40
            y = 80
        }

        overlayView = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#E60D0914"))
            setPadding(24, 18, 24, 18)
        }

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        statusDot = TextView(this).apply {
            text = "● AI Brain (Learning)"
            setTextColor(Color.parseColor("#B84DFF"))
            textSize = 13f
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }

        val pauseBtn = Button(this).apply {
            text = "Pause"
            textSize = 11f
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.parseColor("#2A1B3D"))
            setOnClickListener {
                isPaused = !isPaused
                text = if (isPaused) "Resume" else "Pause"
                statusDot.text = if (isPaused) "● Paused" else "● AI Brain (Learning)"
            }
        }

        val minBtn = Button(this).apply {
            text = "_"
            textSize = 11f
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.parseColor("#2A1B3D"))
        }

        header.addView(statusDot)
        header.addView(pauseBtn)
        header.addView(minBtn)

        val bodyContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }

        chatScroll = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 300)
        }

        chatLogView = TextView(this).apply {
            text = "AI: I just woke up... I don't know what I'm looking at yet.\n"
            setTextColor(Color.parseColor("#F2E6FF"))
            textSize = 12f
        }
        chatScroll.addView(chatLogView)

        val inputRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, 12, 0, 0)
        }

        inputBox = EditText(this).apply {
            hint = "Answer AI or give a tip..."
            setHintTextColor(Color.GRAY)
            setTextColor(Color.WHITE)
            textSize = 12f
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }

        val sendBtn = Button(this).apply {
            text = "Send"
            textSize = 11f
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.parseColor("#7B2CBF"))
            setOnClickListener {
                val msg = inputBox.text.toString().trim()
                if (msg.isNotEmpty()) {
                    lastUserMessage = msg
                    appendChat("You: $msg")
                    inputBox.setText("")
                }
            }
        }

        inputRow.addView(inputBox)
        inputRow.addView(sendBtn)

        bodyContainer.addView(chatScroll)
        bodyContainer.addView(inputRow)

        minBtn.setOnClickListener {
            isMinimized = !isMinimized
            bodyContainer.visibility = if (isMinimized) View.GONE else View.VISIBLE
            minBtn.text = if (isMinimized) "+" else "_"
            params.width = if (isMinimized) 420 else 760
            windowManager.updateViewLayout(overlayView, params)
        }

        header.setOnTouchListener(object : View.OnTouchListener {
            private var initialX = 0
            private var initialY = 0
            private var initialTouchX = 0f
            private var initialTouchY = 0f

            override fun onTouch(v: View?, event: MotionEvent): Boolean {
                when (event.action) {
                    MotionEvent.ACTION_DOWN -> {
                        initialX = params.x
                        initialY = params.y
                        initialTouchX = event.rawX
                        initialTouchY = event.rawY
                        return true
                    }
                    MotionEvent.ACTION_MOVE -> {
                        params.x = initialX + (event.rawX - initialTouchX).toInt()
                        params.y = initialY + (event.rawY - initialTouchY).toInt()
                        windowManager.updateViewLayout(overlayView, params)
                        return true
                    }
                }
                return false
            }
        })

        overlayView.addView(header)
        overlayView.addView(bodyContainer)
        windowManager.addView(overlayView, params)
    }

    private fun appendChat(line: String) {
        chatLogView.append("$line\n")
        chatScroll.post { chatScroll.fullScroll(View.FOCUS_DOWN) }
    }
        private fun captureScreenBase64(): String? {
        val image = imageReader?.acquireLatestImage() ?: return null
        val planes = image.planes
        val buffer = planes[0].buffer
        val pixelStride = planes[0].pixelStride
        val rowStride = planes[0].rowStride
        val rowPadding = rowStride - pixelStride * screenWidth

        val bitmap = Bitmap.createBitmap(
            screenWidth + rowPadding / pixelStride,
            screenHeight,
            Bitmap.Config.ARGB_8888
        )
        bitmap.copyPixelsFromBuffer(buffer)
        image.close()

        val cropped = Bitmap.createBitmap(bitmap, 0, 0, screenWidth, screenHeight)
        val scaled = Bitmap.createScaledBitmap(cropped, 640, (640f * screenHeight / screenWidth).toInt(), true)
        val out = ByteArrayOutputStream()
        scaled.compress(Bitmap.CompressFormat.JPEG, 65, out)
        return Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
    }

    private fun startAiLoop() {
        scope.launch(Dispatchers.IO) {
            while (isActive) {
                delay(4200L)
                if (isPaused || apiKey.isBlank()) continue

                val base64Img = captureScreenBase64() ?: continue
                val currentMemory = memoryFile.readText()
                val userReply = lastUserMessage
                lastUserMessage = ""

                val responseJson = callGemini(base64Img, currentMemory, userReply)
                if (responseJson != null) {
                    val thought = responseJson.optString("say", "")
                    val newLesson = responseJson.optString("new_lesson", "")
                    val actions = responseJson.optJSONArray("actions")

                    if (newLesson.isNotBlank()) {
                        memoryFile.appendText("\n- $newLesson")
                    }

                    withContext(Dispatchers.Main) {
                        if (thought.isNotBlank()) {
                            appendChat("AI: $thought")
                        }
                    }

                    if (actions != null) {
                        for (i in 0 until actions.length()) {
                            val act = actions.getJSONObject(i)
                            val delayBefore = act.optLong("wait_ms", 0L)
                            val xPct = act.optDouble("x_pct", 0.5).toFloat()
                            val yPct = act.optDouble("y_pct", 0.5).toFloat()
                            val holdMs = act.optLong("hold_ms", 60L)

                            if (delayBefore > 0) delay(delayBefore)
                            val tapX = (xPct.coerceIn(0.05f, 0.95f)) * screenWidth
                            val tapY = (yPct.coerceIn(0.05f, 0.95f)) * screenHeight
                            TapAccessibilityService.instance?.performTouch(tapX, tapY, holdMs)
                        }
                    }
                }
            }
        }
    }

    private fun callGemini(base64Image: String, memory: String, userReply: String): JSONObject? {
        return try {
            val host = "generativelanguage" + ".googleapis.com"
            val endpoint = "https://$host/v1beta/models/gemini-2.5-flash-lite:generateContent?key=$apiKey"
            val url = URL(endpoint)
            val conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                setRequestProperty("Content-Type", "application/json")
                doOutput = true
                connectTimeout = 10000
                readTimeout = 15000
            }

            val prompt = """
                You are a brand-new, curious AI that starts out completely clueless and learns by watching the phone screen, experimenting, and asking the user questions.
                Your saved memory so far:
                $memory

                User's latest message/answer to you: "$userReply"

                Look at the screenshot. Respond ONLY with valid JSON (no markdown) in this exact format:
                {
                  "say": "Short 1-2 sentence commentary describing what you see right now, or asking the user a specific question when you are confused or died.",
                  "new_lesson": "If you just learned something new from crashing or from the user's answer, write one short rule to remember forever. Otherwise leave empty string.",
                  "actions": [
                    {"wait_ms": 100, "x_pct": 0.5, "y_pct": 0.5, "hold_ms": 60}
                  ]
                }
                Rules for actions:
                - x_pct and y_pct are screen coordinates from 0.0 to 1.0 (e.g., 0.5, 0.5 is center).
                - hold_ms is how long to press (use 60 for a normal tap/jump, or 400 to 1500 for holding).
                - You can queue 1 to 3 timed actions per turn, or return [] if you are waiting for the user to answer your question.
            """.trimIndent()

            val payload = JSONObject().apply {
                put("contents", JSONArray().put(JSONObject().apply {
                    put("parts", JSONArray().apply {
                        put(JSONObject().put("text", prompt))
                        put(JSONObject().put("inline_data", JSONObject().apply {
                            put("mime_type", "image/jpeg")
                            put("data", base64Image)
                        }))
                    })
                }))
            }

            conn.outputStream.use { it.write(payload.toString().toByteArray()) }
            val responseText = conn.inputStream.bufferedReader().readText()
            val root = JSONObject(responseText)
            val rawText = root.getJSONArray("candidates")
                .getJSONObject(0)
                .getJSONObject("content")
                .getJSONArray("parts")
                .getJSONObject(0)
                .getString("text")
                .replace("```json", "")
                .replace("```", "")
                .trim()

            JSONObject(rawText)
        } catch (e: Exception) {
            scope.launch(Dispatchers.Main) {
                appendChat("AI: (Thinking hiccup: ${e.message?.take(35)})")
            }
            null
        }
    }

    private fun createNotificationChannel() {
        val channel = NotificationChannel("gd_ai_channel", "GD Learning AI", NotificationManager.IMPORTANCE_LOW)
        val mgr = getSystemService(NotificationManager::class.java)
        mgr.createNotificationChannel(channel)
    }

    private fun buildNotification(): Notification {
        return Notification.Builder(this, "gd_ai_channel")
            .setContentTitle("GD Learning AI Active")
            .setContentText("Watching screen and learning...")
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .build()
    }

    override fun onDestroy() {
        super.onDestroy()
        scope.cancel()
        virtualDisplay?.release()
        mediaProjection?.stop()
        if (::overlayView.isInitialized) windowManager.removeView(overlayView)
    }
}
