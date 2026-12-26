package com.voiceclicker2

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.graphics.Rect
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityEvent
import kotlin.coroutines.resume
import kotlin.random.Random
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine

class TapService : AccessibilityService() {
    companion object { @Volatile var instance: TapService? = null }

    override fun onServiceConnected() { instance = this }
    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}
    override fun onInterrupt() {}
    override fun onDestroy() { instance = null; super.onDestroy() }

    private fun jitter(range: Int) = if (range <= 0) 0 else Random.nextInt(-range, range + 1)

    suspend fun tap(x: Float, y: Float, jitterPx: Int = 0): Boolean {
        val path = Path().apply {
            moveTo((x + jitter(jitterPx)).coerceAtLeast(0f), (y + jitter(jitterPx)).coerceAtLeast(0f))
        }
        return dispatch(path, 50)
    }

    suspend fun repeatTap(x: Float, y: Float, count: Int, intervalMs: Long, jitterPx: Int = 8, jitterMs: Int = 40) {
        repeat(count) {
            tap(x, y, jitterPx)
            delay((intervalMs + jitter(jitterMs)).coerceAtLeast(50))
        }
    }

    suspend fun swipe(x: Float, y: Float, x2: Float, y2: Float): Boolean =
        dispatch(Path().apply { moveTo(x, y); lineTo(x2, y2) }, 350)

    private fun nodes(): List<AccessibilityNodeInfo> {
        val out = mutableListOf<AccessibilityNodeInfo>()
        fun walk(n: AccessibilityNodeInfo?) {
            if (n == null || out.size > 300) return
            if (n.isVisibleToUser && !n.isPassword) out += n
            for (i in 0 until n.childCount) walk(n.getChild(i))
        }
        walk(rootInActiveWindow)
        return out
    }
    private fun label(n: AccessibilityNodeInfo) = (n.text ?: n.contentDescription)?.toString()?.trim().orEmpty()

    fun labels(): List<String> = nodes().map(::label).filter { it.isNotEmpty() }.distinct().take(60).map { it.take(60) }

    fun find(target: String): Rect? {
        val all = nodes()
        val hit = all.firstOrNull { label(it).equals(target, true) }
            ?: all.firstOrNull { label(it).contains(target, true) }
        return hit?.let { n -> Rect().also { n.getBoundsInScreen(it) } }
    }

    // Only harmless "go away" buttons; never OK, Allow or Buy
    fun popupButton(): Rect? {
        val safe = listOf("close", "not now", "skip", "no thanks", "maybe later", "dismiss")
        return nodes().firstOrNull { label(it).lowercase() in safe }
            ?.let { n -> Rect().also { n.getBoundsInScreen(it) } }
    }

    private suspend fun dispatch(path: Path, durationMs: Long): Boolean = suspendCancellableCoroutine { cont ->
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, durationMs)).build()
        val accepted = dispatchGesture(gesture, object : GestureResultCallback() {
            override fun onCompleted(g: GestureDescription?) { if (cont.isActive) cont.resume(true) }
            override fun onCancelled(g: GestureDescription?) { if (cont.isActive) cont.resume(false) }
        }, null)
        if (!accepted && cont.isActive) cont.resume(false)
    }
}
