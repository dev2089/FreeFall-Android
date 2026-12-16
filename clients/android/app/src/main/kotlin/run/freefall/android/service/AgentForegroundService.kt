package run.freefall.android.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.os.Build
import android.os.IBinder
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import run.freefall.android.agent.AgentLoop
import run.freefall.android.MainActivity
import run.freefall.android.R

class AgentForegroundService : Service() {
    private var recognizer: SpeechRecognizer? = null
    private var stopped = false
    private var scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var agentJob: Job? = null
    private lateinit var agent: AgentLoop

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        agent = AgentLoop(this, ::showStatus)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopListening()
            return START_NOT_STICKY
        }
        stopped = false
        startForeground(NOTIFICATION_ID, listeningNotification())
        active = true
        beginSpeechRecognition()
        return START_NOT_STICKY
    }

    private fun beginSpeechRecognition() {
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            stopSelf()
            return
        }
        recognizer?.destroy()
        recognizer = SpeechRecognizer.createSpeechRecognizer(this).apply {
            setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: android.os.Bundle?) = Unit
                override fun onBeginningOfSpeech() = Unit
                override fun onRmsChanged(rmsdB: Float) = Unit
                override fun onBufferReceived(buffer: ByteArray?) = Unit
                override fun onEndOfSpeech() = Unit
                override fun onEvent(eventType: Int, params: android.os.Bundle?) = Unit
                override fun onPartialResults(partialResults: android.os.Bundle?) {
                    // Partial hypotheses are deliberately not sent to the agent; wait for a final utterance.
                }
                override fun onResults(results: android.os.Bundle?) {
                    val words = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
                    if (!words.isNullOrBlank()) {
                        val phrase = words.trim().lowercase().trimEnd('.', '!', '?', ',')
                        if (phrase in STOP_LISTENING_PHRASES) {
                            stopListening()
                        } else if (phrase in STOP_TASK_PHRASES) {
                            agentJob?.cancel()
                            showStatus("Current request stopped; listening remains on.")
                        } else {
                            agentJob?.cancel()
                            agentJob = scope.launch {
                                try {
                                    agent.handleTranscript(words)
                                } catch (cancelled: CancellationException) {
                                    throw cancelled
                                } catch (error: Exception) {
                                    showStatus(error.message?.take(140) ?: "The request could not be completed.")
                                }
                            }
                        }
                    }
                    listenAgain()
                }
                override fun onError(error: Int) {
                    if (error != SpeechRecognizer.ERROR_NO_MATCH && error != SpeechRecognizer.ERROR_SPEECH_TIMEOUT) {
                        showStatus("Voice recognition paused (error $error). Retrying…")
                    }
                    if (!stopped) listenAgain()
                }
            })
            startListening(speechIntent())
        }
    }

    private fun listenAgain() {
        recognizer?.cancel()
        android.os.Handler(mainLooper).postDelayed({
            if (!stopped) runCatching { recognizer?.startListening(speechIntent()) }
        }, RESTART_DELAY_MS)
    }

    private fun speechIntent() = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
        putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
        putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
        putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
    }

    private fun stopListening() {
        stopped = true
        recognizer?.cancel()
        recognizer?.destroy()
        recognizer = null
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.listening_channel_name),
                NotificationManager.IMPORTANCE_LOW,
            ).apply { description = "Shown while FreeFall is listening for your requests." }
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    private fun listeningNotification(status: String = "Tap Stop to end listening and phone control."): Notification {
        val openApp = PendingIntent.getActivity(
            this,
            1,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val stop = PendingIntent.getService(
            this,
            2,
            Intent(this, AgentForegroundService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("FreeFall is listening")
            .setContentText(status.take(140))
            .setContentIntent(openApp)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setOngoing(true)
            .addAction(0, getString(R.string.stop_listening), stop)
            .build()
    }

    private fun showStatus(status: String) {
        if (!stopped) {
            getSystemService(NotificationManager::class.java)
                .notify(NOTIFICATION_ID, listeningNotification(status))
        }
    }

    override fun onDestroy() {
        stopped = true
        active = false
        scope.cancel()
        recognizer?.destroy()
        recognizer = null
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val ACTION_START = "run.freefall.android.action.START"
        const val ACTION_STOP = "run.freefall.android.action.STOP"
        @Volatile private var active = false
        fun isActive() = active
        private const val CHANNEL_ID = "freefall-listening"
        private const val NOTIFICATION_ID = 4217
        private const val RESTART_DELAY_MS = 700L
        private val STOP_LISTENING_PHRASES = setOf("stop listening", "stop freefall", "turn off listening")
        private val STOP_TASK_PHRASES = setOf("stop", "cancel", "cancel task", "never mind")
    }
}
