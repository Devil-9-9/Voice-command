package com.voiceclicker2

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityService.ScreenshotResult
import android.accessibilityservice.AccessibilityService.TakeScreenshotCallback
import android.graphics.Bitmap
import android.graphics.Rect
import android.view.Display
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlin.coroutines.resume
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine

private val reader by lazy { TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS) }

private suspend fun AccessibilityService.screenshot(): Bitmap? = suspendCancellableCoroutine { cont ->
    takeScreenshot(Display.DEFAULT_DISPLAY, mainExecutor, object : TakeScreenshotCallback {
        override fun onSuccess(screenshot: ScreenshotResult) {
            val buffer = screenshot.hardwareBuffer
            val copy = Bitmap.wrapHardwareBuffer(buffer, screenshot.colorSpace)?.copy(Bitmap.Config.ARGB_8888, false)
            buffer.close()
            if (cont.isActive) cont.resume(copy)
        }
        override fun onFailure(errorCode: Int) { if (cont.isActive) cont.resume(null) }
    })
}

// Reads text from pixels, for games and custom screens
suspend fun TapService.ocr(): List<Pair<String, Rect>> {
    val image = screenshot() ?: run { delay(500); screenshot() } ?: return emptyList()
    return suspendCancellableCoroutine { cont ->
        reader.process(InputImage.fromBitmap(image, 0))
            .addOnSuccessListener { result ->
                val lines = result.textBlocks.flatMap { it.lines }
                    .mapNotNull { line -> line.boundingBox?.let { line.text to it } }
                if (cont.isActive) cont.resume(lines)
            }
            .addOnFailureListener { if (cont.isActive) cont.resume(emptyList()) }
    }
}

suspend fun TapService.see(): List<String> {
    val own = labels()
    if (own.size >= 5) return own
    return (own + ocr().map { it.first.take(60) }).distinct().take(60)
}

suspend fun TapService.locate(target: String): Rect? =
    find(target) ?: ocr().let { lines ->
        (lines.firstOrNull { it.first.equals(target, true) }
            ?: lines.firstOrNull { it.first.contains(target, true) })?.second
    }
