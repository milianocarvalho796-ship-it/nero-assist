package com.nero.assist

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.media.AudioManager
import android.util.Log
import com.nero.assist.agent.Agent
import com.nero.assist.agent.AssistantController
import com.nero.assist.data.QuickNotesStore
import com.nero.assist.data.Settings
import com.nero.assist.voice.SpeechInput
import com.nero.assist.voice.Speaker
import com.nero.assist.voice.VoskEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

class NeroApp : Application() {

    companion object {
        lateinit var instance: NeroApp
            private set
        const val CHANNEL_WAKE = "nero_wake_silent"
        const val CHANNEL_TASKS = "jarvis_task_results"

        val settings get() = instance.settings
        val vosk get() = instance.vosk
        val speech get() = instance.speech
        val controller get() = instance.controller
        val memory get() = instance.memory
        val quickNotes get() = instance.quickNotes

        suspend fun speakInstruction(text: String) {
            instance.speaker.rate = settings.speechRate
            instance.speaker.pitch = settings.speechPitch
            instance.speaker.speak(text)
        }

        fun speakAlert(text: String, onFinished: (() -> Unit)? = null) {
            instance.alertScope.launch {
                try {
                    if (instance.settings.spokenAlertsEnabled) {
                        instance.alertMutex.withLock {
                            instance.alertSpeaker.rate = settings.speechRate
                            instance.alertSpeaker.pitch = settings.speechPitch
                            if (!instance.alertSpeaker.speakOffline(text)) {
                                Log.w("Jarvis", "Nenhuma voz pt-BR offline está instalada para os avisos.")
                            }
                        }
                    }
                } finally {
                    onFinished?.invoke()
                }
            }
        }

        fun speakNotificationAlert(text: String, critical: Boolean) {
            if (!settings.smartNotificationsEnabled) return
            speakAlertNow(text, critical)
        }

        suspend fun speakTaskCompletion() {
            instance.alertMutex.withLock {
                instance.alertSpeaker.rate = settings.speechRate
                instance.alertSpeaker.pitch = settings.speechPitch
                instance.alertSpeaker.speak("Tarefa concluída, quer ver o resultado?")
            }
        }

        private fun speakAlertNow(text: String, critical: Boolean) {
            instance.alertScope.launch {
                instance.alertMutex.withLock {
                    val audio = instance.getSystemService(AudioManager::class.java)
                    val originalVolume = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
                    val maxVolume = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                    val lowerVolume = settings.focusMode && critical && maxVolume > 0
                    try {
                        if (lowerVolume) {
                            audio.setStreamVolume(
                                AudioManager.STREAM_MUSIC,
                                minOf(originalVolume, (maxVolume / 3).coerceAtLeast(1)),
                                0,
                            )
                        }
                        instance.alertSpeaker.rate = settings.speechRate
                        instance.alertSpeaker.pitch = settings.speechPitch
                        instance.alertSpeaker.speak(text)
                    } finally {
                        if (lowerVolume) audio.setStreamVolume(AudioManager.STREAM_MUSIC, originalVolume, 0)
                    }
                }
            }
        }
    }

    val settings by lazy { Settings(this) }
    val vosk by lazy { VoskEngine(this) }
    val speech by lazy { SpeechInput(this, vosk, settings) }
    private val speaker by lazy { Speaker(this) }
    internal val alertSpeaker by lazy { Speaker(this) }
    internal val alertScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    internal val alertMutex = Mutex()
    val memory by lazy { com.nero.assist.data.MemoryStore(this, settings) }
    val quickNotes by lazy { QuickNotesStore(this) }
    private val learner by lazy { com.nero.assist.agent.MemoryLearner(memory, settings) }
    private val agent by lazy { Agent(this, settings, memory) }
    val controller by lazy { AssistantController(this, settings, speech, speaker, agent, memory, learner) }

    override fun onCreate() {
        super.onCreate()
        instance = this
        com.nero.assist.service.AccessibilityGuard.ensureEnabled(this)
        getSystemService(NotificationManager::class.java).deleteNotificationChannel("nero_wake") // canal antigo (barulhento)
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL_WAKE, "Jarvis ouvindo", NotificationManager.IMPORTANCE_MIN).apply {
                setSound(null, null)
                enableVibration(false)
                description = "Mantém o Jarvis escutando a palavra de ativação"
                setShowBadge(false)
            },
        )
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL_TASKS, "Tarefas do Jarvis", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "Resultado de tarefas executadas em segundo plano"
                setShowBadge(true)
            },
        )
    }
}
