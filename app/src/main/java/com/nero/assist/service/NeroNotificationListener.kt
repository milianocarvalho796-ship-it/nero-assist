package com.nero.assist.service

import android.app.Notification
import android.app.RemoteInput
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log
import com.nero.assist.NeroApp
import com.nero.assist.tools.ContactResolver
import com.nero.assist.tools.Text
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Lê as notificações ativas para o Jarvis poder resumi-las, responder (RemoteInput) e limpar.
 * Nada é salvo em disco: tudo vem de [getActiveNotifications] na hora do pedido.
 */
class NeroNotificationListener : NotificationListenerService() {

    private val alertScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    data class Item(
        val id: Int,
        val key: String,
        val pkg: String,
        val app: String,
        val title: String,
        val text: String,
        val postTime: Long,
        val canReply: Boolean,
        val clearable: Boolean,
    )

    override fun onListenerConnected() {
        instance = this
        everEnabled(this, true)
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        if (sbn != null && NeroApp.settings.smartNotificationsEnabled && relevant(sbn)) {
            val critical = isCallNotification(sbn.notification) || sbn.packageName == WHATSAPP
            if (NeroApp.settings.focusMode && !critical) return
            alertScope.launch {
                notificationPrompt(sbn)?.let { NeroApp.speakNotificationAlert(it, critical) }
            }
        }
    }

    override fun onListenerDisconnected() {
        if (instance === this) instance = null
    }

    override fun onDestroy() {
        if (instance === this) instance = null
        super.onDestroy()
    }

    private fun appLabel(pkg: String): String = runCatching {
        packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString()
    }.getOrDefault(pkg)

    private fun textOf(n: Notification): String {
        val ex = n.extras
        // Conversas (MessagingStyle): últimas mensagens com remetente
        @Suppress("DEPRECATION")
        val msgs = ex.getParcelableArray(Notification.EXTRA_MESSAGES)?.mapNotNull { it as? Bundle }
        if (!msgs.isNullOrEmpty()) {
            return msgs.takeLast(3).joinToString(" | ") { b ->
                val sender = b.getCharSequence("sender")?.toString()
                val t = b.getCharSequence("text")?.toString().orEmpty()
                if (sender.isNullOrBlank()) t else "$sender: $t"
            }
        }
        ex.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)?.takeIf { it.isNotEmpty() }?.let { lines ->
            return lines.takeLast(3).joinToString(" | ")
        }
        return (ex.getCharSequence(Notification.EXTRA_BIG_TEXT) ?: ex.getCharSequence(Notification.EXTRA_TEXT))
            ?.toString().orEmpty()
    }

    private fun replyAction(n: Notification): Notification.Action? =
        n.actions?.firstOrNull { a -> a.remoteInputs?.any { it.allowFreeFormInput } == true }

    private fun relevant(sbn: StatusBarNotification): Boolean {
        val n = sbn.notification
        if (sbn.packageName == packageName) return false
        if (n.flags and Notification.FLAG_GROUP_SUMMARY != 0) return false
        val call = isCallNotification(n)
        if (n.flags and Notification.FLAG_ONGOING_EVENT != 0 && replyAction(n) == null && !call) return false
        if (n.category == Notification.CATEGORY_TRANSPORT || n.category == Notification.CATEGORY_PROGRESS) return false
        if (!NeroApp.settings.notificationPackageEnabled(sbn.packageName) && !call) return false
        if (sbn.packageName == INSTAGRAM && !isDirectMessage(n)) return false
        val title = n.extras.getCharSequence(Notification.EXTRA_TITLE)
        return call || !title.isNullOrBlank() || textOf(n).isNotBlank()
    }

    private fun isCallNotification(notification: Notification): Boolean =
        notification.category == Notification.CATEGORY_CALL

    private fun isDirectMessage(notification: Notification): Boolean {
        val text = listOf(
            notification.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty(),
            textOf(notification),
            notification.channelId.orEmpty(),
        ).joinToString(" ").lowercase()
        val socialNoise = listOf(
            "curtiu sua", "curtiu a sua", "gostou da sua", "liked your", "liked a",
            "story", "stories", "novo seguidor", "começou a seguir", "started following",
        )
        if (socialNoise.any(text::contains)) return false
        @Suppress("DEPRECATION")
        val messages = notification.extras.getParcelableArray(Notification.EXTRA_MESSAGES)
        return notification.category == Notification.CATEGORY_MESSAGE ||
            !messages.isNullOrEmpty() ||
            listOf("mensagem", "message", "direct", "dm").any(text::contains)
    }

    private fun notificationPrompt(sbn: StatusBarNotification): String? {
        val notification = sbn.notification
        val sender = resolveSender(senderOf(notification))
        if (isCallNotification(notification)) {
            val name = sender.ifBlank { "Alguém" }
            return "$name está ligando, quer que eu atenda ou mande mensagem?"
        }
        return when (sbn.packageName) {
            WHATSAPP -> "${sender.ifBlank { "Alguém" }} mandou mensagem no WhatsApp. Quer que eu leia?"
            INSTAGRAM -> "${sender.ifBlank { "Alguém" }} mandou uma mensagem no Instagram. Quer que eu leia?"
            FREE_FIRE -> "Chegou um aviso do Free Fire. Quer que eu leia?"
            else -> null
        }
    }

    private fun senderOf(notification: Notification): String {
        @Suppress("DEPRECATION")
        val messages = notification.extras.getParcelableArray(Notification.EXTRA_MESSAGES)
            ?.mapNotNull { it as? Bundle }
        val latestSender = messages?.asReversed()?.firstNotNullOfOrNull {
            it.getCharSequence("sender")?.toString()?.takeIf { sender -> sender.isNotBlank() }
        }
        if (!latestSender.isNullOrBlank()) return latestSender

        val title = notification.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val text = textOf(notification).substringBefore(':').trim()
        val candidate = if (text.isNotBlank() && text != textOf(notification)) text else title
        return candidate.takeUnless { isGenericSender(it) }.orEmpty()
    }

    private fun resolveSender(sender: String): String {
        if (sender.isBlank() || !ContactResolver.hasPermission(this)) return sender
        return ContactResolver.search(this, sender)
            .firstOrNull { Text.score(sender, it.name) >= 0.9 }
            ?.name ?: sender
    }

    private fun isGenericSender(value: String): Boolean {
        val normalized = Text.norm(value)
        return normalized in setOf(
            "whatsapp", "instagram", "free fire", "new message", "nova mensagem",
            "incoming call", "chamada recebida", "chamada de voz",
        ) || normalized.startsWith("incoming call") || normalized.startsWith("chamada recebida")
    }

    /**
     * Snapshot atual, mais recentes primeiro. Com [assign], renumera os ids curtos (1, 2, 3…) que
     * responder/limpar usam; sem ele, mantém os ids da última leitura (0 = notificação nova, sem id).
     */
    fun snapshot(assign: Boolean = false): List<Item> {
        val list = runCatching { activeNotifications }.getOrNull().orEmpty()
            .filter(::relevant)
            .sortedByDescending { it.postTime }
        if (assign) { ids.clear(); list.forEachIndexed { i, sbn -> ids[i + 1] = sbn.key } }
        val byKey = ids.entries.associate { (k, v) -> v to k }
        return list.map { sbn ->
            val n = sbn.notification
            Item(
                id = byKey[sbn.key] ?: 0,
                key = sbn.key,
                pkg = sbn.packageName,
                app = appLabel(sbn.packageName),
                title = n.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty(),
                text = textOf(n),
                postTime = sbn.postTime,
                canReply = replyAction(n) != null,
                clearable = sbn.isClearable,
            )
        }
    }

    fun find(key: String): StatusBarNotification? =
        runCatching { activeNotifications }.getOrNull()?.firstOrNull { it.key == key }

    /** Responde pela própria notificação (como o botão "Responder" do Android). */
    fun reply(key: String, message: String): Boolean {
        val sbn = find(key) ?: return false
        val action = replyAction(sbn.notification) ?: return false
        return try {
            val inputs = action.remoteInputs
            val results = Bundle().apply { inputs.forEach { putCharSequence(it.resultKey, message) } }
            val intent = Intent().addFlags(Intent.FLAG_RECEIVER_FOREGROUND)
            RemoteInput.addResultsToIntent(inputs, intent, results)
            action.actionIntent.send(this, 0, intent)
            true
        } catch (e: Exception) {
            Log.w("Jarvis", "falha ao responder notificação", e)
            false
        }
    }

    fun dismiss(keys: List<String>) = keys.forEach { runCatching { cancelNotification(it) } }

    companion object {
        private const val WHATSAPP = "com.whatsapp"
        private const val INSTAGRAM = "com.instagram.android"
        private const val FREE_FIRE = "com.dts.freefireth"

        @Volatile var instance: NeroNotificationListener? = null
            private set
        val isOn get() = instance != null

        /** id curto → key da notificação (da última leitura). */
        val ids = mutableMapOf<Int, String>()

        fun component(ctx: Context) = ComponentName(ctx, NeroNotificationListener::class.java)

        fun isEnabled(ctx: Context): Boolean {
            val flat = Settings.Secure.getString(ctx.contentResolver, "enabled_notification_listeners").orEmpty()
            val me = component(ctx).flattenToString()
            return flat.split(':').any { it.equals(me, ignoreCase = true) }
        }

        private const val PREFS = "nero_guard"
        /** Marca que o usuário já liberou o acesso alguma vez (só então o guard pode religar). */
        fun everEnabled(ctx: Context, set: Boolean? = null): Boolean {
            val p = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            if (set != null) p.edit().putBoolean("notif_ever", set).apply()
            return p.getBoolean("notif_ever", false)
        }
    }
}
