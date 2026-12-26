package com.voiceclicker2

import android.content.Context
import android.graphics.Rect
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.*
import org.json.JSONArray
import org.json.JSONObject

object Commands {
    suspend fun parse(context: Context, said: String, labels: List<String>): JSONArray = withContext(Dispatchers.IO) {
        val prefs = context.getSharedPreferences("p", Context.MODE_PRIVATE)
        val base = prefs.getString("url", "")!!.trimEnd('/')
        require(base.startsWith("https://")) { "Set your Vercel link" }
        val body = JSONObject().put("password", prefs.getString("pass", ""))
            .put("command", said).put("labels", JSONArray(labels)).toString()
        val c = URL("$base/api/command").openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 10_000; c.readTimeout = 30_000; c.doOutput = true
            c.setRequestProperty("Content-Type", "application/json")
            c.outputStream.use { it.write(body.toByteArray()) }
            val code = c.responseCode
            val text = (if (code < 400) c.inputStream else c.errorStream).bufferedReader().readText()
            check(code == 200) { "$code $text" }
            JSONObject(text).getJSONArray("steps")
        } finally { c.disconnect() }
    }

    suspend fun run(context: Context, tapper: TapService, steps: JSONArray, screen: Rect): String {
        var note = "🎤"
        val jitter = context.getSharedPreferences("p", Context.MODE_PRIVATE).getBoolean("jitter", true)
        val px = if (jitter) 8 else 0
        val ms = if (jitter) 40 else 0
        fun x(v: Double) = (v.coerceIn(0.0, 999.0) / 1000 * screen.width()).toFloat()
        fun y(v: Double) = (v.coerceIn(0.0, 999.0) / 1000 * screen.height()).toFloat()

        for (i in 0 until minOf(steps.length(), 10)) {
            val s = steps.getJSONObject(i)
            val count = s.optInt("count", 1).coerceIn(1, 500)
            val gap = s.optLong("interval_ms", 500).coerceIn(100, 10_000)
            when (val action = s.getString("action")) {
                "tap", "repeat_tap" -> {
                    val target = s.optString("target")
                    val (tx, ty) = if (target.isNotEmpty()) {
                        var r = tapper.locate(target)
                        if (r == null) tapper.popupButton()?.let {
                            tapper.tap(it.exactCenterX(), it.exactCenterY())
                            delay(900)
                            r = tapper.locate(target)
                        }
                        if (r == null) {
                            // Screen is not what we expected: ask the AI once more
                            val other = parse(context, "tap $target", tapper.see()).getJSONObject(0).optString("target")
                            if (other.isNotEmpty()) r = tapper.locate(other)
                        }
                        val found = r ?: error("Not found: $target")
                        found.exactCenterX() to found.exactCenterY()
                    } else {
                        require(s.has("x") && s.has("y")) { "Say where to tap" }
                        x(s.getDouble("x")) to y(s.getDouble("y"))
                    }
                    // Feedback loop: check single taps; repeat taps stay fast with no AI calls
                    val before = if (count == 1) tapper.see() else null
                    tapper.repeatTap(tx, ty, count, gap, px, ms)
                    if (before != null) {
                        delay(900)
                        if (tapper.see() == before) note = "⚠ Screen did not change"
                    }
                }
                "swipe", "scroll" -> {
                    var d = s.optString("direction", "up")
                    // Scrolling down means the finger moves up
                    if (action == "scroll") d = mapOf("up" to "down", "down" to "up", "left" to "right", "right" to "left")[d] ?: d
                    val p = when (d) {
                        "down" -> listOf(500, 300, 500, 750)
                        "left" -> listOf(850, 500, 150, 500)
                        "right" -> listOf(150, 500, 850, 500)
                        else -> listOf(500, 750, 500, 300)
                    }.map { it.toDouble() }
                    repeat(count) {
                        tapper.swipe(x(p[0]), y(p[1]), x(p[2]), y(p[3]))
                        delay(gap)
                    }
                }
                "wait" -> delay(s.optLong("ms", 1000).coerceIn(0, 60_000))
                "stop" -> return note
                else -> error("Unknown action: $action")
            }
        }
        return note
    }
}
