package run.freefall.android

import android.Manifest
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.delay
import run.freefall.android.accessibility.PhoneAccessibilityService
import run.freefall.android.provider.ProviderPreset
import run.freefall.android.provider.ProviderProfile
import run.freefall.android.provider.ProviderSettingsStore
import run.freefall.android.service.AgentForegroundService

class MainActivity : ComponentActivity() {
    private val accessibilityEnabled = mutableStateOf(false)

    private val permissionRequest = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        val audioGranted = it[Manifest.permission.RECORD_AUDIO] == true ||
            checkSelfPermission(Manifest.permission.RECORD_AUDIO) == android.content.pm.PackageManager.PERMISSION_GRANTED
        val notificationsGranted = Build.VERSION.SDK_INT < 33 ||
            it[Manifest.permission.POST_NOTIFICATIONS] == true ||
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == android.content.pm.PackageManager.PERMISSION_GRANTED
        if (audioGranted && notificationsGranted) startListeningService()
        else Toast.makeText(this, "Microphone and notification permissions are needed for listening and its stop control.", Toast.LENGTH_LONG).show()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val settings = ProviderSettingsStore(this)
        setContent {
            MaterialTheme {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    FreeFallHome(
                        initialProfile = settings.loadProfile(),
                        initiallyConfiguredProviders = settings.savedProviders(),
                        onLoadProvider = settings::loadProfile,
                        onSaveProvider = { profile, key ->
                            val error = runCatching {
                                settings.save(profile, key)
                            }.exceptionOrNull()
                            Toast.makeText(
                                this,
                                if (error == null) "Provider settings saved on this device" else "Could not save provider settings",
                                Toast.LENGTH_SHORT,
                            ).show()
                            error == null
                        },
                        onStartListening = ::requestListeningPermissions,
                        onStopListening = { stopService(Intent(this, AgentForegroundService::class.java)) },
                        onOpenAccessibility = {
                            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                        },
                        accessibilityEnabled = accessibilityEnabled.value,
                    )
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        accessibilityEnabled.value = PhoneAccessibilityService.isEnabled(this)
    }

    private fun requestListeningPermissions() {
        val permissions = buildList {
            if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                add(Manifest.permission.RECORD_AUDIO)
            }
            if (Build.VERSION.SDK_INT >= 33 &&
                checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED
            ) {
                add(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
        if (permissions.isEmpty()) startListeningService() else permissionRequest.launch(permissions.toTypedArray())
    }

    private fun startListeningService() {
        ContextCompat.startForegroundService(this, Intent(this, AgentForegroundService::class.java).setAction(AgentForegroundService.ACTION_START))
    }
}

@Composable
private fun FreeFallHome(
    initialProfile: ProviderProfile,
    initiallyConfiguredProviders: Set<ProviderPreset>,
    onLoadProvider: (ProviderPreset) -> ProviderProfile,
    onSaveProvider: (ProviderProfile, String) -> Boolean,
    onStartListening: () -> Unit,
    onStopListening: () -> Unit,
    onOpenAccessibility: () -> Unit,
    accessibilityEnabled: Boolean,
) {
    var preset by remember { mutableStateOf(initialProfile.preset) }
    var baseUrl by remember { mutableStateOf(initialProfile.baseUrl) }
    var model by remember { mutableStateOf(initialProfile.model) }
    var apiKey by remember { mutableStateOf("") }
    val configuredProviders = remember { mutableStateOf(initiallyConfiguredProviders) }
    var listening by remember { mutableStateOf(AgentForegroundService.isActive()) }
    var settingsExpanded by remember { mutableStateOf(initiallyConfiguredProviders.isEmpty()) }
    val configured = preset in configuredProviders.value

    LaunchedEffect(Unit) {
        while (true) {
            listening = AgentForegroundService.isActive()
            delay(500)
        }
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 22.dp, vertical = 20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text("FREEFALL", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        Text("Your phone,\nworking with you.", style = MaterialTheme.typography.headlineLarge)
        Text("Voice and screen control. The agent acts on your request without asking before each action; stop it any time.", style = MaterialTheme.typography.bodyLarge)
        Text(
            "While listening, Android speech recognition transcribes your voice (it may use a network service). For each request, the transcript, screen image, and visible accessibility text go to your selected provider or custom HTTPS endpoint; the API key is sent there too. Password fields are omitted from accessibility text and their detected rectangles are masked in the image, but other screen content is not redacted and may be private. Avoid sensitive screens. Provider data handling and charges depend on that endpoint. Android permission dialogs and the ongoing microphone notification remain in control.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(if (listening) "Listening is on" else "Ready when you are", style = MaterialTheme.typography.titleMedium)
                Text(
                    if (listening) "Microphone active. Say ‘stop’ to cancel the current task or ‘stop listening’ to end voice control. You can also stop here or in Android’s notification; an action already sent to Android may still finish."
                    else "Start listening to speak requests while using your phone.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(onClick = {
                        if (!accessibilityEnabled) onOpenAccessibility()
                        else if (configured) {
                            onStartListening()
                        } else settingsExpanded = true
                    }, enabled = !listening) { Text(if (listening) "Listening…" else "Start listening") }
                    if (listening) OutlinedButton(onClick = onStopListening) { Text("Stop") }
                }
            }
        }

        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Phone control", style = MaterialTheme.typography.titleMedium)
                Text(
                    if (accessibilityEnabled) "Accessibility control is enabled."
                    else "Enable FreeFall in Android Accessibility settings to let it read controls and act in apps.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                if (!accessibilityEnabled) OutlinedButton(onClick = onOpenAccessibility) { Text("Open Accessibility settings") }
            }
        }

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("AI provider", style = MaterialTheme.typography.titleMedium)
            TextButton(onClick = { settingsExpanded = !settingsExpanded }) { Text(if (settingsExpanded) "Hide" else "Configure") }
        }
        Text("${preset.label} · $model", style = MaterialTheme.typography.bodyMedium)

        if (settingsExpanded) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Provider preset", style = MaterialTheme.typography.labelLarge)
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    ProviderPreset.entries.forEach { option ->
                        val selected = option == preset
                        OutlinedButton(
                            modifier = Modifier.fillMaxWidth(),
                            onClick = {
                                preset = option
                                val profile = onLoadProvider(option)
                                baseUrl = profile.baseUrl
                                model = profile.model
                            },
                        ) { Text((if (selected) "✓  " else "") + option.label) }
                    }
                }
                OutlinedTextField(baseUrl, { baseUrl = it }, Modifier.fillMaxWidth(), label = { Text("HTTPS API address") }, singleLine = true)
                OutlinedTextField(model, { model = it }, Modifier.fillMaxWidth(), label = { Text("Model name") }, singleLine = true)
                OutlinedTextField(
                    apiKey,
                    { apiKey = it },
                    Modifier.fillMaxWidth(),
                    label = { Text(if (configured && apiKey.isEmpty()) "API key saved securely · enter to replace" else preset.keyLabel) },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                )
                Button(onClick = {
                    if (onSaveProvider(ProviderProfile(preset, baseUrl.trim(), model.trim()), apiKey)) {
                        if (apiKey.isNotBlank()) configuredProviders.value = configuredProviders.value + preset
                        apiKey = ""
                    }
                }) { Text("Save provider") }
                Text("Your key is encrypted on this device and sent to the selected provider for requests.", style = MaterialTheme.typography.bodySmall)
            }
        }
        Spacer(Modifier.height(20.dp))
    }
}
