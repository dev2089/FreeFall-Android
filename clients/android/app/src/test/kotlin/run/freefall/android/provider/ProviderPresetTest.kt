package run.freefall.android.provider

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ProviderPresetTest {
    @Test
    fun bundledProviderDefaultsUseHttpsAndHaveModelNames() {
        ProviderPreset.entries.filterNot { it == ProviderPreset.OPENAI_COMPATIBLE }.forEach { preset ->
            assertNull(validateProviderProfile(ProviderProfile(preset, preset.defaultBaseUrl, preset.defaultModel)))
        }
    }

    @Test
    fun rejectsCleartextAndCredentialsInProviderUrl() {
        val base = ProviderProfile(ProviderPreset.OPENAI_COMPATIBLE, "http://10.0.0.5/v1", "model")
        assertEquals("Provider connections must use HTTPS.", validateProviderProfile(base))
        val credentialUrl = base.copy(baseUrl = "https://user:secret@example.com/v1")
        assertEquals("Do not put keys or other credentials in the provider address.", validateProviderProfile(credentialUrl))
    }

    @Test
    fun requiresModelName() {
        val profile = ProviderProfile(ProviderPreset.OPENAI, ProviderPreset.OPENAI.defaultBaseUrl, " ")
        assertEquals("Choose a model name.", validateProviderProfile(profile))
    }
}
