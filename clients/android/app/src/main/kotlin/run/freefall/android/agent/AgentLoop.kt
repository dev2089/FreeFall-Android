package run.freefall.android.agent

import android.content.Context
import android.content.Intent
import android.app.ActivityManager
import android.os.Bundle
import android.os.PowerManager
import android.view.accessibility.AccessibilityNodeInfo
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import run.freefall.android.accessibility.PhoneAccessibilityService
import run.freefall.android.provider.ProviderSettingsStore
import org.json.JSONArray
import org.json.JSONObject
import kotlin.coroutines.resume

class AgentLoop(
    context: Context,
    private val onStatus: (String) -> Unit,
) {
    private val appContext = context.applicationContext
    private val settings = ProviderSettingsStore(appContext)
    private val provider = AiProviderClient()
    private val requestMutex = Mutex()

    suspend fun handleTranscript(requestText: String) = requestMutex.withLock { runRequest(requestText) }

    private suspend fun runRequest(requestText: String) {
        val profile = settings.loadProfile()
        val apiKey = settings.apiKey(profile.preset)
            ?: error("Add an API key for ${profile.preset.label} in FreeFall settings.")
        PhoneAccessibilityService.current() ?: error("Enable FreeFall in Android Accessibility settings first.")
        require(requestText.isNotBlank())
        var progress = requestText
        onStatus("Working on your request")

        while (true) {
            kotlinx.coroutines.currentCoroutineContext().ensureActive()
            checkDeviceHeadroom()
            val current = PhoneAccessibilityService.current()
                ?: error("Android disconnected FreeFall's Accessibility service.")
            val image = current.captureJpeg(maxEdge = 960, quality = 58, redactBounds = current.passwordBounds())
            val screenJson = screenJson(current.screenTree(), image.width, image.height, image.displayWidth, image.displayHeight)
            val answer = provider.plan(profile, apiKey, progress, image.jpeg, screenJson)
            val plan = AgentPlanParser.parse(answer)
            onStatus(plan.status.ifBlank { "Acting on the screen" })
            if (plan.done) {
                onStatus(plan.status.ifBlank { "Task complete" })
                return
            }
            val action = plan.actions.singleOrNull()
                ?: error(plan.status.ifBlank { "The provider did not return a next action." })
            execute(current, action, image.width, image.height, image.displayWidth, image.displayHeight)
            delay(actionDelay())
            progress = "Original request: $requestText\nLast action: ${action.describe()}\n" +
                "Inspect the updated screen and decide the next action. Do not repeat an action unless needed."
        }
    }

    private fun checkDeviceHeadroom() {
        val memory = ActivityManager.MemoryInfo()
        (appContext.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager).getMemoryInfo(memory)
        check(!memory.lowMemory && memory.availMem >= MIN_AVAILABLE_MEMORY_BYTES) {
            "Paused because Android reports low available memory. Close other apps, then try again."
        }
        val power = appContext.getSystemService(Context.POWER_SERVICE) as PowerManager
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
            check(power.currentThermalStatus < PowerManager.THERMAL_STATUS_SEVERE) {
                "Paused because the phone is too hot. Let it cool, then try again."
            }
        }
    }

    private fun actionDelay(): Long {
        val power = appContext.getSystemService(Context.POWER_SERVICE) as PowerManager
        return if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q &&
            power.currentThermalStatus >= PowerManager.THERMAL_STATUS_MODERATE
        ) THROTTLED_ACTION_DELAY_MS else ACTION_DELAY_MS
    }

    private suspend fun execute(
        service: PhoneAccessibilityService,
        action: AgentAction,
        screenWidth: Int,
        screenHeight: Int,
        displayWidth: Int,
        displayHeight: Int,
    ) {
        kotlinx.coroutines.currentCoroutineContext().ensureActive()
        fun point(x: Float, y: Float) = ScreenCoordinates.toDisplay(
            x, y, screenWidth, screenHeight, displayWidth, displayHeight,
        )
        when (action) {
            is AgentAction.Tap -> point(action.x, action.y).let { (x, y) -> service.tapAndWait(x, y) }
            is AgentAction.Swipe -> {
                val (x1, y1) = point(action.x1, action.y1)
                val (x2, y2) = point(action.x2, action.y2)
                service.swipeAndWait(x1, y1, x2, y2, action.durationMs)
            }
            is AgentAction.TypeText -> {
                val root = service.rootInActiveWindow ?: error("No active app is available for typing.")
                val focused = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
                root.recycle()
                if (focused == null) error("There is no focused text field.")
                try {
                    val arguments = Bundle().apply { putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, action.text) }
                    if (!focused.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, arguments)) {
                        error("The active text field did not accept text.")
                    }
                } finally {
                    focused.recycle()
                }
            }
            AgentAction.Back -> if (!service.pressBack()) error("Android did not accept Back.")
            AgentAction.Home -> if (!service.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_HOME)) {
                error("Android did not accept Home.")
            }
            is AgentAction.Scroll -> {
                val x = screenWidth / 2f
                val top = (screenHeight * 0.28f)
                val bottom = (screenHeight * 0.78f)
                val (fromX, fromY, toX, toY) = when (action.direction) {
                    "up" -> listOf(x, bottom, x, top)
                    "down" -> listOf(x, top, x, bottom)
                    "left" -> listOf(screenWidth * 0.82f, screenHeight / 2f, screenWidth * 0.18f, screenHeight / 2f)
                    else -> listOf(screenWidth * 0.18f, screenHeight / 2f, screenWidth * 0.82f, screenHeight / 2f)
                }
                val (displayX1, displayY1) = point(fromX, fromY)
                val (displayX2, displayY2) = point(toX, toY)
                service.swipeAndWait(displayX1, displayY1, displayX2, displayY2, 420L)
            }
            is AgentAction.OpenApp -> {
                val launch = appContext.packageManager.getLaunchIntentForPackage(action.packageName)
                    ?: error("Android could not open the requested app.")
                launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                appContext.startActivity(launch)
            }
        }
    }

    private fun screenJson(
        nodes: List<PhoneAccessibilityService.ScreenNode>,
        imageWidth: Int,
        imageHeight: Int,
        displayWidth: Int,
        displayHeight: Int,
    ): String {
        val array = JSONArray()
        nodes.forEach { node ->
            array.put(JSONObject()
                .put("role", node.className)
                .put("text", node.text)
                .put("description", node.description)
                .put("id", node.viewId)
                .put("clickable", node.clickable)
                .put("editable", node.editable)
                .put("enabled", node.enabled)
                .put("bounds", JSONArray(ScreenCoordinates.boundsInImage(
                    node.bounds, imageWidth, imageHeight, displayWidth, displayHeight,
                )))
                .put("depth", node.depth))
        }
        return array.toString()
    }

    private fun AgentAction.describe(): String = when (this) {
        is AgentAction.Tap -> "tap"
        is AgentAction.Swipe -> "swipe"
        is AgentAction.TypeText -> "type ${text.length} characters"
        AgentAction.Back -> "Back"
        AgentAction.Home -> "Home"
        is AgentAction.Scroll -> "scroll $direction"
        is AgentAction.OpenApp -> "open app"
    }

    private companion object {
        const val ACTION_DELAY_MS = 900L
        const val THROTTLED_ACTION_DELAY_MS = 1800L
        const val MIN_AVAILABLE_MEMORY_BYTES = 180L * 1024L * 1024L
    }
}
private suspend fun PhoneAccessibilityService.tapAndWait(x: Float, y: Float) = awaitGesture { callback -> tap(x, y, callback) }

private suspend fun PhoneAccessibilityService.swipeAndWait(x1: Float, y1: Float, x2: Float, y2: Float, duration: Long) =
    awaitGesture { callback -> swipe(x1, y1, x2, y2, duration, callback) }

private suspend fun awaitGesture(start: ((Boolean) -> Unit) -> Unit) = kotlinx.coroutines.suspendCancellableCoroutine { continuation ->
    start { success ->
        if (continuation.isActive) {
            if (success) continuation.resume(Unit) else continuation.resumeWith(
                Result.failure(IllegalStateException("Android rejected the requested gesture.")),
            )
        }
    }
}
