package com.nero.assist.data

import android.content.Context
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

data class HudMarkerPosition(val xPercent: Float, val yPercent: Float)

val HUD_MARKER_LABELS = listOf("Atirar", "Mirar", "Agachar", "Gelo")

private val DEFAULT_HUD_POSITIONS = linkedMapOf(
    "Atirar" to HudMarkerPosition(0.90f, 0.76f),
    "Mirar" to HudMarkerPosition(0.76f, 0.72f),
    "Agachar" to HudMarkerPosition(0.89f, 0.88f),
    "Gelo" to HudMarkerPosition(0.12f, 0.78f),
)

enum class Provider(val label: String, val defaultBaseUrl: String, val defaultModel: String) {
    GEMINI(
        "Google Gemini",
        "https://generativelanguage.googleapis.com/v1beta/openai/",
        "gemini-flash-lite-latest",
    ),
    ANTHROPIC(
        "Anthropic Claude",
        "https://api.anthropic.com/",
        "claude-haiku-5-5",
    ),
    OPENAI_COMPAT(
        "OpenAI-compatível (Hermes / OpenRouter / Ollama)",
        "http://192.168.0.10:8642/v1/",
        "hermes-agent",
    ),
}

/** Configurações persistentes simples (SharedPreferences). */
class Settings(context: Context) {
    private val sp = context.getSharedPreferences("nero", Context.MODE_PRIVATE)

    var provider: Provider
        get() = runCatching { Provider.valueOf(sp.getString("provider", null)!!) }.getOrDefault(Provider.GEMINI)
        set(v) = sp.edit().putString("provider", v.name).apply()

    var apiKey: String
        get() = sp.getString("apiKey_${provider.name}", "") ?: ""
        set(v) = sp.edit().putString("apiKey_${provider.name}", v.trim()).apply()

    var baseUrl: String
        get() = sp.getString("baseUrl_${provider.name}", null)?.takeIf { it.isNotBlank() } ?: provider.defaultBaseUrl
        set(v) = sp.edit().putString("baseUrl_${provider.name}", v.trim()).apply()

    var model: String
        get() = sp.getString("model_${provider.name}", null)?.takeIf { it.isNotBlank() } ?: provider.defaultModel
        set(v) = sp.edit().putString("model_${provider.name}", v.trim()).apply()

    var wakeWord: String
        get() {
            val stored = sp.getString("wakeWord", "jarvis") ?: "jarvis"
            if (stored.equals("nero", ignoreCase = true)) {
                sp.edit().putString("wakeWord", "jarvis").apply()
                return "jarvis"
            }
            return stored
        }
        set(v) = sp.edit().putString("wakeWord", v.trim().lowercase()).apply()

    var wakeWordEnabled: Boolean
        get() = sp.getBoolean("wakeEnabled", false)
        set(v) = sp.edit().putBoolean("wakeEnabled", v).apply()

    /** Chave do Gemini (usada também para transcrever voz, mesmo se o cérebro for outro provedor). */
    val geminiKey: String get() = sp.getString("apiKey_GEMINI", "") ?: ""

    /** true = transcreve a voz com o Gemini (entende pt-BR + inglês); false = reconhecedor do Android. */
    var geminiStt: Boolean
        get() = sp.getBoolean("geminiStt", true)
        set(v) = sp.edit().putBoolean("geminiStt", v).apply()

    /** Analisa o uso e sugere memórias (sempre pergunta antes de guardar). */
    var learnEnabled: Boolean
        get() = sp.getBoolean("learnEnabled", true)
        set(v) = sp.edit().putBoolean("learnEnabled", v).apply()

    /** Fala "Pode falar, tô aqui" ao ser chamado. */
    var greetOnWake: Boolean
        get() = sp.getBoolean("greetOnWake", true)
        set(v) = sp.edit().putBoolean("greetOnWake", v).apply()

    /** Alertas falados de sistema, sintetizados por uma voz pt-BR instalada no aparelho. */
    var spokenAlertsEnabled: Boolean
        get() = sp.getBoolean("spokenAlertsEnabled", false)
        set(v) = sp.edit().putBoolean("spokenAlertsEnabled", v).apply()

    var speechRate: Float
        get() = sp.getFloat("speechRate", 1.05f).coerceIn(0.5f, 2f)
        set(v) = sp.edit().putFloat("speechRate", v.coerceIn(0.5f, 2f)).apply()

    var speechPitch: Float
        get() = sp.getFloat("speechPitch", 0.84f).coerceIn(0.5f, 2f)
        set(v) = sp.edit().putFloat("speechPitch", v.coerceIn(0.5f, 2f)).apply()

    var responseTone: String
        get() = sp.getString("responseTone", "normal")
            ?.takeIf { it in setOf("normal", "formal", "corrected") } ?: "normal"
        set(v) {
            require(v in setOf("normal", "formal", "corrected"))
            sp.edit().putString("responseTone", v).apply()
        }

    var focusMode: Boolean
        get() = sp.getBoolean("focusMode", false)
        set(v) = sp.edit().putBoolean("focusMode", v).apply()

    var smartNotificationsEnabled: Boolean
        get() = sp.getBoolean("smartNotificationsEnabled", true)
        set(v) = sp.edit().putBoolean("smartNotificationsEnabled", v).apply()

    var whatsappNotificationsEnabled: Boolean
        get() = sp.getBoolean("notif_whatsapp", true)
        set(v) = sp.edit().putBoolean("notif_whatsapp", v).apply()

    var instagramNotificationsEnabled: Boolean
        get() = sp.getBoolean("notif_instagram", true)
        set(v) = sp.edit().putBoolean("notif_instagram", v).apply()

    var freeFireNotificationsEnabled: Boolean
        get() = sp.getBoolean("notif_freefire", true)
        set(v) = sp.edit().putBoolean("notif_freefire", v).apply()

    fun notificationPackageEnabled(packageName: String): Boolean = when (packageName) {
        "com.whatsapp" -> whatsappNotificationsEnabled
        "com.instagram.android" -> instagramNotificationsEnabled
        "com.dts.freefireth" -> freeFireNotificationsEnabled
        else -> false
    }

    var hudEnabled: Boolean
        get() = sp.getBoolean("hudEnabled", false)
        set(v) = sp.edit().putBoolean("hudEnabled", v).apply()

    var hudCalibrationEnabled: Boolean
        get() = sp.getBoolean("hudCalibrationEnabled", false)
        set(v) = sp.edit().putBoolean("hudCalibrationEnabled", v).apply()

    var hudCoordinatesJson: String
        get() = sp.getString("hudCoordinatesJson", encodeHudPositions(DEFAULT_HUD_POSITIONS))
            ?: encodeHudPositions(DEFAULT_HUD_POSITIONS)
        set(value) {
            parseHudCoordinates(value)
            sp.edit().putString("hudCoordinatesJson", value).apply()
        }

    fun hudMarkerPositions(): Map<String, HudMarkerPosition> = parseHudCoordinates(hudCoordinatesJson)

    fun setHudMarkerPosition(label: String, position: HudMarkerPosition) {
        require(label in HUD_MARKER_LABELS) { "Marcador HUD desconhecido." }
        val positions = hudMarkerPositions().toMutableMap()
        positions[label] = HudMarkerPosition(position.xPercent.coerceIn(0f, 1f), position.yPercent.coerceIn(0f, 1f))
        hudCoordinatesJson = encodeHudPositions(positions)
    }

    fun parseHudCoordinates(raw: String): Map<String, HudMarkerPosition> {
        val root = try {
            Json.parseToJsonElement(raw).jsonObject
        } catch (e: Exception) {
            throw IllegalArgumentException("JSON inválido: ${e.message.orEmpty()}", e)
        }
        return HUD_MARKER_LABELS.associateWith { label ->
            val marker = root[label]?.let { element ->
                try {
                    element.jsonObject
                } catch (e: Exception) {
                    throw IllegalArgumentException("Coordenadas inválidas para $label.", e)
                }
            } ?: throw IllegalArgumentException("Faltam as coordenadas de $label.")
            val x = marker["xPercent"]?.jsonPrimitive?.doubleOrNull?.toFloat()
                ?: throw IllegalArgumentException("xPercent inválido para $label.")
            val y = marker["yPercent"]?.jsonPrimitive?.doubleOrNull?.toFloat()
                ?: throw IllegalArgumentException("yPercent inválido para $label.")
            require(x.isFinite() && x in 0f..1f && y.isFinite() && y in 0f..1f) {
                "As coordenadas de $label precisam estar entre 0 e 1."
            }
            HudMarkerPosition(x, y)
        }
    }

    private fun encodeHudPositions(positions: Map<String, HudMarkerPosition>): String =
        JsonObject(HUD_MARKER_LABELS.associateWith { label ->
            val position = positions[label] ?: DEFAULT_HUD_POSITIONS.getValue(label)
            JsonObject(
                mapOf(
                    "xPercent" to JsonPrimitive(position.xPercent.toDouble()),
                    "yPercent" to JsonPrimitive(position.yPercent.toDouble()),
                ),
            )
        }).toString()

    var reticleOpacity: Float
        get() = sp.getFloat("reticleOpacity", 0.72f).coerceIn(0.1f, 1f)
        set(v) = sp.edit().putFloat("reticleOpacity", v.coerceIn(0.1f, 1f)).apply()

    var overlayBinaryColor: String
        get() = sp.getString("overlayBinaryColor", "amber")
            ?.takeIf { it in setOf("amber", "green", "blue", "red") } ?: "amber"
        set(v) {
            require(v in setOf("amber", "green", "blue", "red"))
            sp.edit().putString("overlayBinaryColor", v).apply()
        }

    /** Memória de preferências do usuário (ex.: player_musica = youtube_music). */
    fun preferences(): Map<String, String> {
        val raw = sp.getString("prefs", null) ?: return emptyMap()
        return runCatching {
            Json.parseToJsonElement(raw).let { it as JsonObject }
                .mapValues { it.value.jsonPrimitive.contentOrNull ?: "" }
        }.getOrDefault(emptyMap())
    }

    fun setPreference(key: String, value: String?) {
        val m = preferences().toMutableMap()
        if (value.isNullOrBlank()) m.remove(key) else m[key] = value
        sp.edit().putString("prefs", JsonObject(m.mapValues { JsonPrimitive(it.value) }).toString()).apply()
    }
}
