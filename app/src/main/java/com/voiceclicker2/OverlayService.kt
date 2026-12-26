package com.voiceclicker2

import android.app.*
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Color
import android.graphics.PixelFormat
import android.os.Bundle
import android.os.IBinder
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.view.*
import android.widget.TextView
import kotlin.math.abs
import kotlinx.coroutines.*

class OverlayService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var job: Job? = null
    private var bubble: TextView? = null
    private lateinit var wm: WindowManager

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == "STOP") { stopSelf(); return START_NOT_STICKY }
        getSystemService(NotificationManager::class.java)
            .createNotificationChannel(NotificationChannel("mic", "Overlay", NotificationManager.IMPORTANCE_LOW))
        val stop = PendingIntent.getService(this, 0, Intent(this, javaClass).setAction("STOP"), PendingIntent.FLAG_IMMUTABLE)
        val note = Notification.Builder(this, "mic")
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("Voice Clicker is on")
            .addAction(Notification.Action.Builder(null, "Stop", stop).build())
            .build()
        startForeground(1, note, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
        val host = TapService.instance ?: run { stopSelf(); return START_NOT_STICKY }
        bubble?.let { runCatching { wm.removeView(it) } }
        showBubble(host)
        return START_NOT_STICKY
    }

    private fun showBubble(host: TapService) {
        // An accessibility overlay floats without "Display over other apps"
        wm = host.getSystemService(WindowManager::class.java)
        val view = TextView(host).apply {
            text = "🎤"; textSize = 22f; setTextColor(Color.WHITE)
            setBackgroundColor(0xEE4527A0.toInt()); setPadding(36, 28, 36, 28)
        }
        val lp = WindowManager.LayoutParams(-2, -2, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, PixelFormat.TRANSLUCENT)
        lp.gravity = Gravity.TOP or Gravity.START
        lp.y = 200
        var downX = 0f; var downY = 0f; var startX = 0; var startY = 0; var moved = false
        val slop = ViewConfiguration.get(this).scaledTouchSlop
        view.setOnTouchListener { _, e ->
            when (e.action) {
                MotionEvent.ACTION_DOWN -> { downX = e.rawX; downY = e.rawY; startX = lp.x; startY = lp.y; moved = false }
                MotionEvent.ACTION_MOVE -> {
                    val dx = e.rawX - downX; val dy = e.rawY - downY
                    if (abs(dx) > slop || abs(dy) > slop) moved = true
                    if (moved) { lp.x = startX + dx.toInt(); lp.y = startY + dy.toInt(); wm.updateViewLayout(view, lp) }
                }
                MotionEvent.ACTION_UP -> if (!moved) { if (e.eventTime - e.downTime > 600) stopAll() else listen() }
            }
            true
        }
        wm.addView(view, lp)
        bubble = view
    }

    private var recognizer: SpeechRecognizer? = null

    private fun status(text: String) { bubble?.text = text }

    private fun stopAll() { recognizer?.cancel(); job?.cancel(); status("🎤") }

    private fun listen() {
        if (!SpeechRecognizer.isRecognitionAvailable(this)) return status("No speech service")
        val r = recognizer ?: SpeechRecognizer.createSpeechRecognizer(this).also { recognizer = it }
        r.setRecognitionListener(object : RecognitionListener {
            override fun onResults(results: Bundle) {
                val said = results.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
                if (said != null) handle(said) else status("🎤")
            }
            override fun onError(error: Int) = status("🎤 retry ($error)")
            override fun onReadyForSpeech(params: Bundle?) = status("👂 Speak")
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {}
            override fun onPartialResults(partialResults: Bundle?) {}
            override fun onEvent(eventType: Int, params: Bundle?) {}
        })
        r.startListening(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM))
    }

    private fun handle(said: String) {
        // "Stop" is handled on the phone, with no AI call and no delay
        val words = said.lowercase().split(Regex("\\s+"))
        if (words.any { it in listOf("stop", "ruko", "रुको", "बंद") }) return stopAll()
        val tapper = TapService.instance ?: return status("Enable Accessibility")
        job?.cancel()
        job = scope.launch {
            try {
                status("🧠 $said")
                val steps = Commands.parse(this@OverlayService, said, tapper.see())
                status("▶ Running")
                status(Commands.run(this@OverlayService, tapper, steps, wm.currentWindowMetrics.bounds))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                status("⚠ ${e.message?.take(60)}")
            }
        }
    }

    override fun onDestroy() {
        scope.cancel()
        recognizer?.destroy()
        bubble?.let { runCatching { wm.removeView(it) } }
        bubble = null
        super.onDestroy()
    }
}
