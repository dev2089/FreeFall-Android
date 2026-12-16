package run.freefall.android.accessibility

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.accessibilityservice.GestureDescription
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.hardware.HardwareBuffer
import android.os.Build
import android.view.Display
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

class PhoneAccessibilityService : AccessibilityService() {
    override fun onServiceConnected() {
        super.onServiceConnected()
        serviceInfo = serviceInfo.apply {
            flags = flags or AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS or
                AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
        }
        active = this
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit

    override fun onInterrupt() = Unit

    override fun onDestroy() {
        if (active === this) active = null
        super.onDestroy()
    }

    fun tap(x: Float, y: Float, callback: (Boolean) -> Unit = {}) {
        val path = Path().apply { moveTo(x, y) }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, TAP_DURATION_MS))
            .build()
        dispatchGesture(gesture, object : GestureResultCallback() {
            override fun onCompleted(gestureDescription: GestureDescription?) = callback(true)
            override fun onCancelled(gestureDescription: GestureDescription?) = callback(false)
        }, null)
    }

    fun swipe(x1: Float, y1: Float, x2: Float, y2: Float, durationMs: Long, callback: (Boolean) -> Unit = {}) {
        val path = Path().apply { moveTo(x1, y1); lineTo(x2, y2) }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, durationMs.coerceIn(120, 1800)))
            .build()
        dispatchGesture(gesture, object : GestureResultCallback() {
            override fun onCompleted(gestureDescription: GestureDescription?) = callback(true)
            override fun onCancelled(gestureDescription: GestureDescription?) = callback(false)
        }, null)
    }

    fun pressBack(): Boolean = performGlobalAction(GLOBAL_ACTION_BACK)

    fun screenTree(maxNodes: Int = 500, maxChars: Int = 24_000): List<ScreenNode> {
        val root = rootInActiveWindow ?: return emptyList()
        val result = ArrayList<ScreenNode>()
        val queue = ArrayDeque<Triple<AccessibilityNodeInfo, Int, Boolean>>()
        queue.add(Triple(root, 0, false))
        var chars = 0
        while (queue.isNotEmpty() && result.size < maxNodes && chars < maxChars) {
            val (node, depth, inPasswordSubtree) = queue.removeFirst()
            val password = inPasswordSubtree || node.isPassword
            if (!password) {
                val text = node.text?.toString().orEmpty().take(MAX_NODE_TEXT)
                val description = node.contentDescription?.toString().orEmpty().take(MAX_NODE_TEXT)
                val bounds = android.graphics.Rect().also(node::getBoundsInScreen)
                if (text.isNotBlank() || description.isNotBlank() || node.isClickable || node.isEditable) {
                    result += ScreenNode(
                        className = node.className?.toString().orEmpty().take(160),
                        text = text,
                        description = description,
                        viewId = node.viewIdResourceName?.take(160).orEmpty(),
                        clickable = node.isClickable,
                        editable = node.isEditable,
                        enabled = node.isEnabled,
                        bounds = intArrayOf(bounds.left, bounds.top, bounds.right, bounds.bottom),
                        depth = depth,
                    )
                    chars += text.length + description.length
                }
            }
            if (!password) {
                for (i in 0 until node.childCount) node.getChild(i)?.let { queue.add(Triple(it, depth + 1, false)) }
            }
            if (node !== root) node.recycle()
        }
        while (queue.isNotEmpty()) queue.removeFirst().first.recycle()
        root.recycle()
        return result
    }

    fun passwordBounds(): List<Rect> {
        val root = rootInActiveWindow ?: return emptyList()
        val result = mutableListOf<Rect>()
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)
        while (queue.isNotEmpty()) {
            val node = queue.removeFirst()
            if (node.isPassword) {
                result += Rect().also(node::getBoundsInScreen)
            } else {
                for (i in 0 until node.childCount) node.getChild(i)?.let(queue::add)
            }
            if (node !== root) node.recycle()
        }
        root.recycle()
        while (queue.isNotEmpty()) queue.removeFirst().recycle()
        return result
    }

    suspend fun captureJpeg(
        maxEdge: Int = 1280,
        quality: Int = 65,
        redactBounds: List<Rect> = emptyList(),
    ): CapturedScreen =
        suspendCancellableCoroutine { continuation ->
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
                continuation.resumeWithException(IllegalStateException("Screen capture needs Android 11 or newer."))
                return@suspendCancellableCoroutine
            }
            takeScreenshot(Display.DEFAULT_DISPLAY, mainExecutor, object : TakeScreenshotCallback {
                override fun onSuccess(result: ScreenshotResult) {
                    if (!continuation.isActive) {
                        result.hardwareBuffer.close()
                        return
                    }
                    var source: Bitmap? = null
                    var scaled: Bitmap? = null
                    try {
                        val buffer: HardwareBuffer = result.hardwareBuffer
                        val displayWidth = buffer.width
                        val displayHeight = buffer.height
                        source = Bitmap.wrapHardwareBuffer(buffer, result.colorSpace)
                        buffer.close()
                        val bitmap = source ?: throw IllegalStateException("Android returned an empty screen image.")
                        val ratio = minOf(1f, maxEdge.toFloat() / maxOf(bitmap.width, bitmap.height))
                        scaled = if (ratio < 1f) Bitmap.createScaledBitmap(
                            bitmap,
                            (bitmap.width * ratio).toInt().coerceAtLeast(1),
                            (bitmap.height * ratio).toInt().coerceAtLeast(1),
                            true,
                        ) else bitmap
                        if (redactBounds.isNotEmpty()) {
                            val writable = Bitmap.createBitmap(scaled!!.width, scaled!!.height, Bitmap.Config.ARGB_8888)
                            val canvas = Canvas(writable)
                            canvas.drawBitmap(scaled!!, 0f, 0f, null)
                            val paint = Paint().apply { color = Color.BLACK; style = Paint.Style.FILL }
                            redactBounds.forEach { bounds ->
                                val imageBounds = Rect(
                                    (bounds.left * scaled!!.width / displayWidth),
                                    (bounds.top * scaled!!.height / displayHeight),
                                    (bounds.right * scaled!!.width / displayWidth),
                                    (bounds.bottom * scaled!!.height / displayHeight),
                                )
                                canvas.drawRect(imageBounds, paint)
                            }
                            if (scaled !== source) scaled?.recycle()
                            scaled = writable
                        }
                        val encoded = java.io.ByteArrayOutputStream().use { output ->
                            check(scaled!!.compress(Bitmap.CompressFormat.JPEG, quality.coerceIn(35, 90), output))
                            output.toByteArray()
                        }
                        continuation.resume(CapturedScreen(encoded, scaled!!.width, scaled!!.height, displayWidth, displayHeight))
                    } catch (error: Exception) {
                        continuation.resumeWithException(error)
                    } finally {
                        if (scaled !== source) scaled?.recycle()
                        source?.recycle()
                    }
                }

                override fun onFailure(errorCode: Int) {
                    if (continuation.isActive) continuation.resumeWithException(
                        IllegalStateException("Android screen capture failed (code $errorCode)."),
                    )
                }
            })
        }

    data class CapturedScreen(
        val jpeg: ByteArray,
        val width: Int,
        val height: Int,
        val displayWidth: Int,
        val displayHeight: Int,
    )

    data class ScreenNode(
        val className: String,
        val text: String,
        val description: String,
        val viewId: String,
        val clickable: Boolean,
        val editable: Boolean,
        val enabled: Boolean,
        val bounds: IntArray,
        val depth: Int,
    )

    companion object {
        private const val TAP_DURATION_MS = 90L
        private const val MAX_NODE_TEXT = 500
        @Volatile private var active: PhoneAccessibilityService? = null

        fun current(): PhoneAccessibilityService? = active

        fun isEnabled(context: Context): Boolean {
            val expected = "${context.packageName}/${PhoneAccessibilityService::class.java.name}"
            val enabled = android.provider.Settings.Secure.getString(
                context.contentResolver,
                android.provider.Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
            ).orEmpty()
            return enabled.split(':').any { it.equals(expected, ignoreCase = true) }
        }
    }
}
