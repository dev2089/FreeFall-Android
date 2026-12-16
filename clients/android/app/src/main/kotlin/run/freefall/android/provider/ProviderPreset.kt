package run.freefall.android.provider

enum class ProviderPreset(
    val label: String,
    val defaultBaseUrl: String,
    val defaultModel: String,
    val keyLabel: String,
) {
    OPENAI("OpenAI", "https://api.openai.com/v1", "gpt-4.1", "OpenAI API key"),
    ANTHROPIC("Anthropic", "https://api.anthropic.com/v1", "claude-sonnet-5", "Anthropic API key"),
    GEMINI("Google Gemini", "https://generativelanguage.googleapis.com/v1beta", "gemini-3.8-flash", "Gemini API key"),
    OPENROUTER("OpenRouter", "https://openrouter.ai/api/v1", "google/gemini-3.8-flash", "OpenRouter API key"),
    OPENAI_COMPATIBLE("OpenAI-compatible", "", "", "Provider API key"),
}

data class ProviderProfile(
    val preset: ProviderPreset = ProviderPreset.GEMINI,
    val baseUrl: String = ProviderPreset.GEMINI.defaultBaseUrl,
    val model: String = ProviderPreset.GEMINI.defaultModel,
)

fun validateProviderProfile(profile: ProviderProfile): String? {
    if (profile.model.isBlank()) return "Choose a model name."
    if (profile.baseUrl.isBlank()) return "Enter the provider's HTTPS API address."
    val uri = runCatching { java.net.URI(profile.baseUrl) }.getOrNull()
        ?: return "The provider address is not a valid URL."
    if (uri.scheme != "https" || uri.host.isNullOrBlank()) return "Provider connections must use HTTPS."
    if (uri.userInfo != null || uri.query != null || uri.fragment != null) {
        return "Do not put keys or other credentials in the provider address."
    }
    return null
}
