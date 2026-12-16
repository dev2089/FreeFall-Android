package run.freefall.android.agent

import org.json.JSONObject

data class AgentPlan(val actions: List<AgentAction>, val done: Boolean, val status: String)

sealed interface AgentAction {
    data class Tap(val x: Float, val y: Float) : AgentAction
    data class Swipe(val x1: Float, val y1: Float, val x2: Float, val y2: Float, val durationMs: Long) : AgentAction
    data class TypeText(val text: String) : AgentAction
    data object Back : AgentAction
    data object Home : AgentAction
    data class Scroll(val direction: String) : AgentAction
    data class OpenApp(val packageName: String) : AgentAction
}

object AgentPlanParser {
    fun parse(response: String): AgentPlan {
        val json = JSONObject(stripFence(response))
        val actionsJson = json.optJSONArray("actions") ?: org.json.JSONArray()
        require(actionsJson.length() <= MAX_ACTIONS_PER_PLAN) { "The provider returned too many actions." }
        val actions = buildList {
            for (index in 0 until actionsJson.length()) {
                val item = actionsJson.optJSONObject(index) ?: error("The provider returned an invalid action.")
                when (item.optString("type")) {
                    "tap" -> add(AgentAction.Tap(finite(item, "x"), finite(item, "y")))
                    "swipe" -> add(AgentAction.Swipe(
                        finite(item, "x1"), finite(item, "y1"), finite(item, "x2"), finite(item, "y2"),
                        item.optLong("duration_ms", 350).coerceIn(120, 1800),
                    ))
                    "type" -> {
                        val text = item.optString("text")
                        require(text.isNotEmpty() && text.length <= MAX_TYPE_CHARS) { "The provider returned invalid text." }
                        add(AgentAction.TypeText(text))
                    }
                    "back" -> add(AgentAction.Back)
                    "home" -> add(AgentAction.Home)
                    "scroll" -> {
                        val direction = item.optString("direction").lowercase()
                        require(direction in SCROLL_DIRECTIONS) { "The provider returned an invalid scroll direction." }
                        add(AgentAction.Scroll(direction))
                    }
                    "open_app" -> {
                        val packageName = item.optString("package")
                        require(packageName.matches(PACKAGE_NAME)) { "The provider returned an invalid app identifier." }
                        add(AgentAction.OpenApp(packageName))
                    }
                    else -> error("The provider returned an unsupported action.")
                }
            }
        }
        return AgentPlan(actions, json.optBoolean("done", false), json.optString("status").take(240))
    }

    private fun finite(json: JSONObject, key: String): Float {
        val number = json.optDouble(key, Double.NaN)
        require(number.isFinite() && number in -100_000.0..100_000.0) { "The provider returned invalid screen coordinates." }
        return number.toFloat()
    }

    private fun stripFence(response: String): String {
        val trimmed = response.trim()
        if (!trimmed.startsWith("```")) return trimmed
        return trimmed.substringAfter('\n').substringBeforeLast("```").trim()
    }

    private val PACKAGE_NAME = Regex("^[A-Za-z0-9_]+(?:\\.[A-Za-z0-9_]+)+$")
    private val SCROLL_DIRECTIONS = setOf("up", "down", "left", "right")
    private const val MAX_ACTIONS_PER_PLAN = 1
    private const val MAX_TYPE_CHARS = 2_000
}
