package com.nero.assist.service

import android.Manifest
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.nero.assist.NeroApp
import com.nero.assist.R
import com.nero.assist.ui.ConversationActivity
import kotlinx.coroutines.CancellationException

class BackgroundTaskWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val prompt = inputData.getString(KEY_PROMPT)?.trim().orEmpty()
        if (prompt.isBlank()) return Result.failure()

        return try {
            val result = NeroApp.controller.runBackgroundTask(prompt).take(MAX_RESULT_LENGTH)
            postCompletionNotification(result)
            NeroApp.speakTaskCompletion()
            Result.success()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e("Jarvis", "Background task failed", e)
            Result.failure()
        }
    }

    private fun postCompletionNotification(result: String) {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(applicationContext, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) return

        val intent = Intent(applicationContext, ConversationActivity::class.java)
            .putExtra(ConversationActivity.EXTRA_BACKGROUND_RESULT, result)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        val pendingIntent = PendingIntent.getActivity(
            applicationContext,
            id.hashCode(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(applicationContext, NeroApp.CHANNEL_TASKS)
            .setSmallIcon(R.drawable.ic_jarvis)
            .setContentTitle("Jarvis")
            .setContentText("Tarefa concluída, quer ver o resultado?")
            .setContentIntent(pendingIntent)
            .setAutoCancel(true)
            .build()
        try {
            applicationContext.getSystemService(NotificationManager::class.java)
                .notify(id.hashCode(), notification)
        } catch (e: SecurityException) {
            Log.w("Jarvis", "Notification permission is unavailable for completed background task", e)
        }
    }

    companion object {
        const val KEY_PROMPT = "background_task_prompt"
        private const val MAX_RESULT_LENGTH = 3500
    }
}
