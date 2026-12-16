package run.freefall.android.provider

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

class ProviderSettingsStore(context: Context) {
    private val prefs = context.getSharedPreferences("provider-profile", Context.MODE_PRIVATE)
    private val secrets = context.getSharedPreferences("provider-secret", Context.MODE_PRIVATE)

    fun selectedPreset(): ProviderPreset = runCatching {
        ProviderPreset.valueOf(prefs.getString(KEY_PRESET, null) ?: "GEMINI")
    }.getOrDefault(ProviderPreset.GEMINI)

    fun loadProfile(preset: ProviderPreset = selectedPreset()): ProviderProfile {
        return ProviderProfile(
            preset = preset,
            baseUrl = prefs.getString(baseUrlKey(preset), null) ?: preset.defaultBaseUrl,
            model = prefs.getString(modelKey(preset), null) ?: preset.defaultModel,
        )
    }

    fun hasApiKey(preset: ProviderPreset = loadProfile().preset): Boolean = secrets.contains(secretKey(preset))

    fun savedProviders(): Set<ProviderPreset> = ProviderPreset.entries.filterTo(mutableSetOf()) { hasApiKey(it) }

    fun apiKey(preset: ProviderPreset = loadProfile().preset): String? {
        val encoded = secrets.getString(secretKey(preset), null) ?: return null
        val packed = Base64.decode(encoded, Base64.NO_WRAP)
        require(packed.size > IV_BYTES) { "Stored provider key is invalid." }
        val iv = packed.copyOfRange(0, IV_BYTES)
        val ciphertext = packed.copyOfRange(IV_BYTES, packed.size)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(TAG_BITS, iv))
        return cipher.doFinal(ciphertext).toString(Charsets.UTF_8)
    }

    fun save(profile: ProviderProfile, apiKey: String) {
        validateProviderProfile(profile)?.let { throw IllegalArgumentException(it) }
        require(apiKey.isBlank() || apiKey.length <= MAX_KEY_CHARS) { "Provider key is too long." }
        if (apiKey.isNotBlank()) {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
            val packed = cipher.iv + cipher.doFinal(apiKey.toByteArray(Charsets.UTF_8))
            check(secrets.edit().putString(secretKey(profile.preset), Base64.encodeToString(packed, Base64.NO_WRAP)).commit())
        }
        check(
            prefs.edit()
                .putString(KEY_PRESET, profile.preset.name)
                .putString(baseUrlKey(profile.preset), profile.baseUrl)
                .putString(modelKey(profile.preset), profile.model)
                .commit(),
        )
    }

    private fun getOrCreateKey(): SecretKey {
        val store = KeyStore.getInstance(ANDROID_KEY_STORE).apply { load(null) }
        (store.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEY_STORE)
        generator.init(
            KeyGenParameterSpec.Builder(KEY_ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setRandomizedEncryptionRequired(true)
                .build(),
        )
        return generator.generateKey()
    }

    private fun secretKey(preset: ProviderPreset) = "api_key_${preset.name.lowercase()}"
    private fun baseUrlKey(preset: ProviderPreset) = "base_url_${preset.name.lowercase()}"
    private fun modelKey(preset: ProviderPreset) = "model_${preset.name.lowercase()}"

    private companion object {
        const val KEY_ALIAS = "freefall-provider-key-v1"
        const val ANDROID_KEY_STORE = "AndroidKeyStore"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val TAG_BITS = 128
        const val IV_BYTES = 12
        const val MAX_KEY_CHARS = 4096
        const val KEY_PRESET = "preset"
    }
}
