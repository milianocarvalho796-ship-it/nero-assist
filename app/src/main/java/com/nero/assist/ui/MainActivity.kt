package com.nero.assist.ui

import android.Manifest
import android.annotation.SuppressLint
import android.app.role.RoleManager
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Build
import android.widget.Toast
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.*
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.Canvas
import androidx.compose.ui.draw.drawBehind
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.nero.assist.NeroApp
import com.nero.assist.R
import com.nero.assist.agent.Line
import com.nero.assist.agent.Phase
import com.nero.assist.data.Provider
import com.nero.assist.data.QuickNotesStore
import com.nero.assist.llm.ChatMsg
import com.nero.assist.llm.LlmClient
import com.nero.assist.service.AccessibilityGuard
import com.nero.assist.service.NeroNotificationListener
import com.nero.assist.service.NeroPower
import com.nero.assist.service.NeroAccessibilityService
import com.nero.assist.service.WakeWordService
import com.nero.assist.voice.VoskEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.DateFormat
import java.util.Date
import java.util.Locale

// Paleta tirada do mascote
private val Bg = Color(0xFF07131B)
private val Surface1 = Color(0xFF10232C)
private val Surface2 = Color(0xFF18333D)
private val Navy = Color(0xFF176B72)
private val Sky = Color(0xFF72E0D0)
private val Crimson = Color(0xFFE07070)
private val Ok = Color(0xFF67DDA5)
private val Muted = Color(0xFF8BA8AD)

private enum class Tab(val label: String, val icon: ImageVector) {
    HOME("Início", Icons.Filled.Home),
    NOTES("Notas", Icons.Filled.StickyNote2),
    MEMORY("Memória", Icons.Filled.Psychology),
    SETTINGS("Ajustes", Icons.Filled.Tune),
}

class MainActivity : ComponentActivity() {

    companion object { const val EXTRA_LISTEN = "listen" }

    private var tick by mutableIntStateOf(0)
    private var masterKeyActive by mutableStateOf(false)
    private var waitingMasterKeyStep: String? = null
    private val masterKeyPermissionLauncher = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        tick++
        lifecycleScope.launch {
            if (granted) advanceMasterKey()
            else stopMasterKey("Essa permissão ainda está desativada. Você pode tentar novamente pela Chave Mestra.")
        }
    }
    private var hasValidatedInternet by mutableStateOf(false)
    private val connectivity by lazy { getSystemService(ConnectivityManager::class.java) }
    private val networkCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) = onNetworkChanged()
        override fun onLost(network: Network) = onNetworkChanged()
        override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) = onNetworkChanged()
    }

    private fun onNetworkChanged() {
        runOnUiThread {
            val network = connectivity.activeNetwork
            val capabilities = network?.let(connectivity::getNetworkCapabilities)
            hasValidatedInternet =
                capabilities?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true
        }
    }

    override fun onStart() {
        super.onStart()
        onNetworkChanged()
        connectivity.registerDefaultNetworkCallback(networkCallback)
    }

    override fun onStop() {
        connectivity.unregisterNetworkCallback(networkCallback)
        super.onStop()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(
                colorScheme = darkColorScheme(
                    primary = Sky, onPrimary = Bg, secondary = Crimson,
                    background = Bg, surface = Surface1, surfaceVariant = Surface2,
                ),
            ) {
                Surface(Modifier.fillMaxSize(), color = Bg) { App(tick) }
            }
        }
        if (intent?.getBooleanExtra(EXTRA_LISTEN, false) == true) NeroApp.controller.startVoiceSession()
    }

    override fun onPause() {
        NeroApp.controller.setMainVisible(false)
        super.onPause()
    }

    override fun onResume() {
        super.onResume()
        NeroApp.controller.setMainVisible(true)
        AccessibilityGuard.ensureEnabled(this)
        tick++
        waitingMasterKeyStep?.let { stepId ->
            waitingMasterKeyStep = null
            lifecycleScope.launch {
                kotlinx.coroutines.delay(350)
                val step = masterKeyRequirements().firstOrNull { it.id == stepId }
                if (step?.done == true) advanceMasterKey()
                else stopMasterKey("Ainda falta ${step?.title ?: "uma permissão"}. Ative-a e tente novamente.")
            }
        }
        if (NeroApp.settings.wakeWordEnabled && !WakeWordService.running.value && has(Manifest.permission.RECORD_AUDIO)) {
            WakeWordService.start(this)
        }
    }

    private fun has(p: String) = ContextCompat.checkSelfPermission(this, p) == PackageManager.PERMISSION_GRANTED

    private fun isDefaultAssistant(): Boolean =
        if (Build.VERSION.SDK_INT >= 29) getSystemService(RoleManager::class.java).isRoleHeld(RoleManager.ROLE_ASSISTANT)
        else Settings.Secure.getString(contentResolver, "assistant")?.contains(packageName) == true

    private fun ignoringBattery() = getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(packageName)

    private fun open(intent: Intent) = runCatching { startActivity(intent) }

    private fun brainConfigured() =
        NeroApp.settings.apiKey.isNotBlank() || NeroApp.settings.provider == Provider.OPENAI_COMPAT

    private data class MasterRequirement(
        val id: String,
        val title: String,
        val instruction: String,
        val done: Boolean,
    )

    private fun masterKeyRequirements() = listOf(
        MasterRequirement(
            "overlay", "Sobreposição", "Vou abrir a configuração para permitir que o Jarvis apareça sobre outros aplicativos.",
            Settings.canDrawOverlays(this),
        ),
        MasterRequirement(
            "accessibility", "Acessibilidade", "Agora, ative o serviço Jarvis em Acessibilidade para permitir ações que você solicitar.",
            NeroAccessibilityService.isOn,
        ),
        MasterRequirement(
            "notifications", "Notificações", "Ative o acesso às notificações para o Jarvis poder lê-las quando você pedir.",
            NeroNotificationListener.isEnabled(this) &&
                (Build.VERSION.SDK_INT < 33 || has(Manifest.permission.POST_NOTIFICATIONS)),
        ),
        MasterRequirement(
            "microphone", "Microfone", "Preciso da permissão do microfone para ouvir sua voz.",
            has(Manifest.permission.RECORD_AUDIO),
        ),
        MasterRequirement(
            "battery", "Bateria", "Vou abrir a otimização de bateria. Escolha permitir uso sem restrições para manter o Jarvis disponível.",
            ignoringBattery(),
        ),
    )

    private fun beginMasterKey() {
        if (masterKeyActive) return
        masterKeyActive = true
        lifecycleScope.launch {
            NeroApp.speakInstruction("Chave Mestra iniciada. Vou verificar cinco acessos essenciais e guiar você passo a passo.")
            advanceMasterKey()
        }
    }

    private suspend fun advanceMasterKey() {
        if (!masterKeyActive || isFinishing) return
        tick++
        val next = masterKeyRequirements().firstOrNull { !it.done }
        if (next == null) {
            masterKeyActive = false
            tick++
            if (!brainConfigured()) {
                NeroApp.speakInstruction("Os acessos estão prontos. Antes de conversar, configure uma chave de inteligência artificial nos Ajustes.")
                return
            }
            NeroApp.speakInstruction("Tudo pronto. Iniciando a conversa com o Jarvis.")
            NeroApp.controller.startVoiceSession()
            return
        }
        NeroApp.speakInstruction(next.instruction)
        when (next.id) {
            "microphone" -> requestMasterPermission(Manifest.permission.RECORD_AUDIO)
            "notifications" -> if (NeroNotificationListener.isEnabled(this) && Build.VERSION.SDK_INT >= 33) {
                requestMasterPermission(Manifest.permission.POST_NOTIFICATIONS)
            } else openMasterSettings(next.id)
            else -> openMasterSettings(next.id)
        }
    }

    private fun requestMasterPermission(permission: String) {
        masterKeyPermissionLauncher.launch(permission)
    }

    private fun openMasterSettings(stepId: String) {
        val intent = when (stepId) {
            "overlay" -> Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName"))
            "accessibility" -> Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
            "notifications" -> Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
            "battery" -> Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName"))
            else -> return
        }
        waitingMasterKeyStep = stepId
        try {
            startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            if (stepId == "battery") {
                try {
                    startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
                } catch (_: ActivityNotFoundException) {
                    waitingMasterKeyStep = null
                    lifecycleScope.launch { stopMasterKey("Não foi possível abrir as configurações de bateria neste aparelho.") }
                }
            } else {
                waitingMasterKeyStep = null
                lifecycleScope.launch { stopMasterKey("Não foi possível abrir a configuração de ${masterKeyRequirements().first { it.id == stepId }.title}.") }
            }
        } catch (e: SecurityException) {
            waitingMasterKeyStep = null
            lifecycleScope.launch { stopMasterKey("O Android bloqueou a abertura dessa configuração: ${e.message.orEmpty()}") }
        }
    }

    private suspend fun stopMasterKey(message: String) {
        masterKeyActive = false
        NeroApp.speakInstruction(message)
        tick++
    }

    // ================================================================ Shell

    @Composable
    private fun App(tick: Int) {
        var tab by rememberSaveable { mutableStateOf(Tab.HOME) }
        Scaffold(
            containerColor = Bg,
            bottomBar = {
                NavigationBar(containerColor = Surface1) {
                    Tab.entries.forEach { t ->
                        NavigationBarItem(
                            selected = tab == t, onClick = { tab = t },
                            icon = { Icon(t.icon, null) }, label = { Text(t.label) },
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = Bg, indicatorColor = Sky,
                                unselectedIconColor = Muted, unselectedTextColor = Muted, selectedTextColor = Sky,
                            ),
                        )
                    }
                }
            },
        ) { pad ->
            Box(Modifier.padding(pad).fillMaxSize()) {
                when (tab) {
                    Tab.HOME -> HomeTab(tick) { tab = Tab.SETTINGS }
                    Tab.NOTES -> NotesTab()
                    Tab.MEMORY -> MemoryTab()
                    Tab.SETTINGS -> SettingsTab(tick)
                }
            }
        }
    }

    // ================================================================ Início

    @Composable
    private fun HomeTab(tick: Int, goToSettings: () -> Unit) {
        val ui by NeroApp.controller.state.collectAsState()
        val wake by WakeWordService.running.collectAsState()
        val steps = setupSteps(tick)
        val done = steps.count { it.done }

        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Spacer(Modifier.height(28.dp))
            HeroMascot(
                phase = ui.phase,
                asleep = !wake && ui.phase == Phase.IDLE,
                reticleOpacity = NeroApp.settings.reticleOpacity,
            )
            Spacer(Modifier.height(8.dp))
            Text("Jarvis", fontSize = 32.sp, fontWeight = FontWeight.Bold, color = Color.White)
            ConnectionStatus(hasValidatedInternet && brainConfigured())
            StatusPill(ui.phase, wake)
            Spacer(Modifier.height(14.dp))
            SleepToggle(wake)

            Spacer(Modifier.height(22.dp))
            MasterKeyButton(masterKeyActive, ::beginMasterKey)
            Spacer(Modifier.height(10.dp))
            Text(
                if (masterKeyActive) "A Chave Mestra está guiando sua configuração por voz"
                else if (wake) "Toque para verificar acessos ou diga \"${NeroApp.settings.wakeWord.replaceFirstChar { it.uppercase() }}\""
                else "Verifica acessos essenciais e inicia uma conversa por voz",
                color = Muted, fontSize = 14.sp,
                textAlign = TextAlign.Center,
            )

            Spacer(Modifier.height(22.dp))
            if (done < steps.size) {
                SetupBanner(done, steps.size, goToSettings)
                Spacer(Modifier.height(16.dp))
            }

            SuggestionChips()
            Spacer(Modifier.height(16.dp))
            TypeBox()

            if (ui.lines.isNotEmpty()) {
                Spacer(Modifier.height(18.dp))
                Conversation(ui.lines, ui.partial)
            }
            Spacer(Modifier.height(24.dp))
        }
    }

    @Composable
    private fun ConnectionStatus(cloudAvailable: Boolean) {
        val label = if (cloudAvailable) "[ONLINE NUVEM]" else "[OFFLINE LOCAL]"
        val color = if (cloudAvailable) Ok else Sky
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(label, color = color, fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp)
            if (!cloudAvailable) {
                Text(
                    "Voz, notas e ferramentas locais disponíveis; LLM local ainda não instalado.",
                    color = Muted, fontSize = 11.sp, textAlign = TextAlign.Center,
                    modifier = Modifier.padding(top = 3.dp),
                )
            }
        }
    }

    @Composable
    private fun HeroMascot(phase: Phase, asleep: Boolean, reticleOpacity: Float) {
        val inf = rememberInfiniteTransition(label = "hero")
        val breathe by inf.animateFloat(1f, 1.04f, infiniteRepeatable(tween(1800, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "b")
        val glow by inf.animateFloat(0.25f, 0.55f, infiniteRepeatable(tween(1400), RepeatMode.Reverse), label = "g")
        val active = phase != Phase.IDLE
        Box(Modifier.size(210.dp), contentAlignment = Alignment.Center) {
            Box(
                Modifier.size(190.dp).clip(CircleShape).background(
                    Brush.radialGradient(listOf((if (active) Sky else Navy).copy(alpha = glow), Color.Transparent)),
                ),
            )
            Image(
                painterResource(R.drawable.ic_jarvis), "Mascote do Jarvis",
                Modifier.size(160.dp).graphicsLayer {
                    scaleX = breathe; scaleY = breathe; alpha = if (asleep) 0.45f else 1f
                },
            )
            Canvas(Modifier.fillMaxSize()) {
                val color = Color(0xFFFFC46B).copy(alpha = reticleOpacity)
                val inset = 11.dp.toPx()
                val length = 22.dp.toPx()
                val stroke = 1.5.dp.toPx()
                val right = size.width - inset
                val bottom = size.height - inset
                listOf(
                    Triple(inset, inset, 1f),
                    Triple(right, inset, -1f),
                    Triple(inset, bottom, 1f),
                    Triple(right, bottom, -1f),
                ).forEach { (x, y, direction) ->
                    val dy = if (y < size.height / 2) 1f else -1f
                    drawLine(color, androidx.compose.ui.geometry.Offset(x, y), androidx.compose.ui.geometry.Offset(x + length * direction, y), stroke)
                    drawLine(color, androidx.compose.ui.geometry.Offset(x, y), androidx.compose.ui.geometry.Offset(x, y + length * dy), stroke)
                }
                val mark = Path().apply {
                    moveTo(size.width / 2f, inset)
                    lineTo(size.width / 2f + 5.dp.toPx(), inset + 5.dp.toPx())
                    lineTo(size.width / 2f, inset + 10.dp.toPx())
                    lineTo(size.width / 2f - 5.dp.toPx(), inset + 5.dp.toPx())
                    close()
                }
                drawPath(mark, color, style = Stroke(width = stroke))
            }
            if (asleep) {
                val drift by inf.animateFloat(0f, -10f, infiniteRepeatable(tween(1600), RepeatMode.Reverse), label = "z")
                Text(
                    "z Z", color = Sky, fontSize = 26.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.align(Alignment.TopEnd).padding(end = 18.dp, top = 10.dp)
                        .graphicsLayer { translationY = drift * density },
                )
            }
        }
    }

    /** Seletor grande Dormindo | Acordado (escuta da palavra de ativação). */
    @Composable
    private fun SleepToggle(awake: Boolean) {
        fun set(on: Boolean) {
            if (on == awake) return
            NeroPower.setAwake(this, on)?.let { Toast.makeText(this, it, Toast.LENGTH_LONG).show() }
        }
        Row(
            Modifier.clip(RoundedCornerShape(50)).background(Surface1).padding(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            listOf(
                Triple(false, Icons.Filled.Bedtime, "Dormindo"),
                Triple(true, Icons.Filled.Hearing, "Acordado"),
            ).forEach { (on, icon, label) ->
                val selected = on == awake
                val color = if (on) Ok else Sky
                Row(
                    Modifier.clip(RoundedCornerShape(50))
                        .background(if (selected) color.copy(alpha = 0.18f) else Color.Transparent)
                        .clickable { set(on) }
                        .padding(horizontal = 18.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(icon, null, tint = if (selected) color else Muted, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(label, color = if (selected) color else Muted, fontSize = 15.sp,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal)
                }
            }
        }
    }

    @Composable
    private fun StatusPill(phase: Phase, wake: Boolean) {
        val (label, color) = when (phase) {
            Phase.IDLE -> (if (wake) "Escutando em segundo plano" else "Dormindo · microfone livre") to (if (wake) Ok else Muted)
            Phase.LISTENING -> "Ouvindo…" to Sky
            Phase.THINKING -> "Pensando…" to Color(0xFFFFC46B)
            Phase.SPEAKING -> "Falando…" to Color.White
            Phase.CONFIRMING -> "Aguardando sua confirmação" to Crimson
        }
        Row(
            Modifier.padding(top = 6.dp).background(color.copy(alpha = 0.12f), RoundedCornerShape(50))
                .padding(horizontal = 14.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(8.dp).background(color, CircleShape))
            Spacer(Modifier.width(8.dp))
            Text(label, color = color, fontSize = 13.sp, fontWeight = FontWeight.Medium)
        }
    }

    @Composable
    private fun MasterKeyButton(active: Boolean, onClick: () -> Unit) {
        val amber = Color(0xFFFFC46B)
        Box(
            Modifier.fillMaxWidth().height(78.dp)
                .clickable(enabled = !active, onClick = onClick)
                .drawBehind {
                    val cut = 16.dp.toPx()
                    val outline = Path().apply {
                        moveTo(cut, 0f)
                        lineTo(size.width, 0f)
                        lineTo(size.width, size.height - cut)
                        lineTo(size.width - cut, size.height)
                        lineTo(0f, size.height)
                        lineTo(0f, cut)
                        close()
                    }
                    drawPath(outline, Color(0xFF231B10))
                    drawPath(outline, amber.copy(alpha = if (active) 0.45f else 0.95f), style = Stroke(width = 2.dp.toPx()))
                },
            contentAlignment = Alignment.Center,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
                Icon(Icons.Filled.Key, null, tint = amber, modifier = Modifier.size(26.dp))
                Spacer(Modifier.width(12.dp))
                Column {
                    Text(if (active) "CHAVE MESTRA ATIVA" else "CHAVE MESTRA", color = Color.White, fontWeight = FontWeight.Bold, letterSpacing = 1.1.sp)
                    Text(if (active) "Preparando sua conversa" else "VERIFICAR ACESSOS · INICIAR VOZ", color = amber, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }

    @Composable
    private fun SetupBanner(done: Int, total: Int, onClick: () -> Unit) {
        Card(
            onClick = onClick, modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = Surface2), shape = RoundedCornerShape(18.dp),
        ) {
            Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.RocketLaunch, null, tint = Sky)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text("Termine a configuração", color = Color.White, fontWeight = FontWeight.SemiBold)
                    Text("$done de $total prontos · toque para continuar", color = Muted, fontSize = 13.sp)
                    Spacer(Modifier.height(8.dp))
                    LinearProgressIndicator(
                        progress = { done / total.toFloat() },
                        modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(50)),
                        color = Sky, trackColor = Surface1,
                    )
                }
                Icon(Icons.Filled.ChevronRight, null, tint = Muted)
            }
        }
    }

    @Composable
    private fun SuggestionChips() {
        val ideas = listOf(
            "🎵 Toca uma música" to "Toca uma música animada",
            "⏰ Alarme 7h" to "Cria um alarme para as 7 da manhã",
            "🔦 Lanterna" to "Liga a lanterna",
            "🧠 O que você sabe?" to "O que você sabe sobre mim?",
            "⏱️ Timer 5 min" to "Timer de 5 minutos",
        )
        Column(Modifier.fillMaxWidth()) {
            Text("Experimente", color = Muted, fontSize = 13.sp, modifier = Modifier.padding(bottom = 8.dp))
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ideas.forEach { (label, cmd) ->
                    AssistChip(
                        onClick = { if (brainConfigured()) NeroApp.controller.submitText(cmd) },
                        label = { Text(label) },
                        colors = AssistChipDefaults.assistChipColors(containerColor = Surface1, labelColor = Color.White),
                        border = AssistChipDefaults.assistChipBorder(true, borderColor = Surface2),
                    )
                }
            }
        }
    }

    @Composable
    private fun TypeBox() {
        var text by remember { mutableStateOf("") }
        fun send() { if (text.isNotBlank()) { NeroApp.controller.submitText(text.trim()); text = "" } }
        OutlinedTextField(
            value = text, onValueChange = { text = it },
            modifier = Modifier.fillMaxWidth(),
            placeholder = { Text("Ou digite um comando…", color = Muted) },
            singleLine = true, shape = RoundedCornerShape(16.dp),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
            keyboardActions = KeyboardActions(onSend = { send() }),
            trailingIcon = {
                if (text.isNotBlank()) IconButton(onClick = { send() }) { Icon(Icons.AutoMirrored.Filled.Send, "Enviar", tint = Sky) }
            },
        )
    }

    @Composable
    private fun Conversation(lines: List<Line>, partial: String) {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Conversa recente", color = Muted, fontSize = 13.sp)
            lines.takeLast(8).forEach { l ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = if (l.fromUser) Arrangement.End else Arrangement.Start) {
                    Text(
                        l.text, color = if (l.fromUser) Bg else Color.White, fontSize = 15.sp,
                        modifier = Modifier.widthIn(max = 290.dp)
                            .background(
                                if (l.fromUser) Sky else Surface2,
                                RoundedCornerShape(18.dp, 18.dp, if (l.fromUser) 4.dp else 18.dp, if (l.fromUser) 18.dp else 4.dp),
                            )
                            .padding(horizontal = 14.dp, vertical = 9.dp),
                    )
                }
            }
            if (partial.isNotBlank()) Text("… $partial", color = Muted, fontSize = 14.sp, modifier = Modifier.align(Alignment.End))
        }
    }

    // ================================================================ Memória

    @Composable
    private fun NotesTab() {
        val store = NeroApp.quickNotes
        val notes by store.items.collectAsState()
        var text by remember { mutableStateOf("") }
        val dateFormat = remember {
            DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT, Locale("pt", "BR"))
        }

        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            PageTitle("Notas rápidas", "Salvas apenas neste aparelho; funcionam sem internet.")
            SectionCard {
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it.take(QuickNotesStore.MAX_NOTE_LENGTH) },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Anotação") },
                    placeholder = { Text("Diga ou escreva algo para guardar") },
                    minLines = 3,
                    maxLines = 6,
                    shape = RoundedCornerShape(14.dp),
                )
                Button(
                    onClick = {
                        try {
                            store.add(text)
                            text = ""
                        } catch (e: Exception) {
                            Toast.makeText(this@MainActivity, "Não consegui salvar: ${e.message}", Toast.LENGTH_LONG).show()
                        }
                    },
                    enabled = text.isNotBlank(),
                    modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
                    shape = RoundedCornerShape(14.dp),
                ) {
                    Icon(Icons.Filled.Save, null)
                    Spacer(Modifier.width(8.dp))
                    Text("Salvar nota")
                }
            }
            if (notes.isEmpty()) {
                Text("Nenhuma anotação salva.", color = Muted)
            } else {
                notes.sortedByDescending { it.createdAt }.forEach { note ->
                    SectionCard {
                        Row(verticalAlignment = Alignment.Top) {
                            Column(Modifier.weight(1f)) {
                                Text(dateFormat.format(Date(note.createdAt)), color = Muted, fontSize = 12.sp)
                                Text(note.text, color = Color.White, fontSize = 15.sp, modifier = Modifier.padding(top = 6.dp))
                            }
                            IconButton(onClick = {
                                try {
                                    store.delete(note.id)
                                } catch (e: Exception) {
                                    Toast.makeText(this@MainActivity, "Não consegui apagar: ${e.message}", Toast.LENGTH_LONG).show()
                                }
                            }) {
                                Icon(Icons.Outlined.Delete, "Apagar nota", tint = Muted)
                            }
                        }
                    }
                }
            }
        }
    }

    @Composable
    private fun MemoryTab() {
        val memory = NeroApp.memory
        val items by memory.items.collectAsState()
        var learn by remember { mutableStateOf(NeroApp.settings.learnEnabled) }
        var confirmClear by remember { mutableStateOf(false) }
        val kinds = mapOf(
            "alias" to ("Apelidos" to Icons.Filled.Badge),
            "preference" to ("Preferências" to Icons.Filled.Favorite),
            "routine" to ("Rotinas" to Icons.Filled.Schedule),
            "fact" to ("Sobre você" to Icons.Filled.Person),
        )

        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            PageTitle("Memória", "O que o Jarvis lembra sobre você. Fica só no seu celular.")

            SectionCard {
                ToggleRow(
                    Icons.Filled.AutoAwesome, "Aprender com meu uso",
                    "Ele nota o que você sempre pede e pergunta antes de guardar.", learn,
                ) { learn = it; NeroApp.settings.learnEnabled = it }
                if (memory.pending.isNotEmpty()) {
                    Text(
                        "💡 ${memory.pending.size} sugestão(ões) para perguntar na próxima conversa",
                        color = Sky, fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp),
                    )
                }
            }

            if (items.isEmpty()) {
                SectionCard {
                    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(Icons.Outlined.Lightbulb, null, tint = Muted, modifier = Modifier.size(36.dp))
                        Spacer(Modifier.height(8.dp))
                        Text("Nada guardado ainda", color = Color.White, fontWeight = FontWeight.SemiBold)
                        Text(
                            "Diga \"lembra que a mãe é a Maria\" ou só use o Jarvis normalmente — ele vai sugerindo.",
                            color = Muted, fontSize = 13.sp, textAlign = TextAlign.Center,
                        )
                    }
                }
            } else {
                kinds.forEach { (kind, meta) ->
                    val group = items.filter { it.kind == kind }.sortedByDescending { it.updatedAt }
                    if (group.isNotEmpty()) SectionCard {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(meta.second, null, tint = Sky, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(meta.first, color = Color.White, fontWeight = FontWeight.SemiBold)
                        }
                        Spacer(Modifier.height(6.dp))
                        group.forEach { m ->
                            Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(m.key.replace('_', ' ').replaceFirstChar { it.uppercase() }, color = Muted, fontSize = 12.sp)
                                    Text(m.value, color = Color.White, fontSize = 15.sp)
                                    if (m.source == "learned") Text("aprendido", color = Sky, fontSize = 11.sp)
                                }
                                IconButton(onClick = { memory.delete(m.id) }) {
                                    Icon(Icons.Outlined.Delete, "Apagar", tint = Muted)
                                }
                            }
                        }
                    }
                }
            }

            Text("${memory.actionCount()} ações no histórico de uso", color = Muted, fontSize = 12.sp)
            OutlinedButton(
                onClick = { if (confirmClear) { memory.clearAll(); confirmClear = false } else confirmClear = true },
                modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp),
            ) {
                Icon(Icons.Outlined.DeleteForever, null, tint = if (confirmClear) Crimson else Muted)
                Spacer(Modifier.width(8.dp))
                Text(if (confirmClear) "Toque de novo para apagar TUDO" else "Apagar memória e histórico",
                    color = if (confirmClear) Crimson else Color.White)
            }
        }
    }

    // ================================================================ Ajustes

    private data class Step(
        val icon: ImageVector, val title: String, val why: String, val done: Boolean, val action: () -> Unit,
    )

    @SuppressLint("BatteryLife")
    @Composable
    private fun setupSteps(tick: Int): List<Step> {
        val perms = buildList {
            add(Manifest.permission.RECORD_AUDIO); add(Manifest.permission.READ_CONTACTS)
            add(Manifest.permission.CALL_PHONE); add(Manifest.permission.SEND_SMS)
            add(Manifest.permission.READ_CALENDAR); add(Manifest.permission.ACCESS_COARSE_LOCATION)
            if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
        }
        var permTick by remember { mutableIntStateOf(0) }
        val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { permTick++ }
        val model by NeroApp.vosk.state.collectAsState()
        key(tick, permTick) {}
        val missing = perms.filterNot { has(it) }
        val modelTitle = when (val m = model) {
            is VoskEngine.ModelState.Downloading -> "Baixando voz offline… ${m.percent}%"
            is VoskEngine.ModelState.Failed -> "Voz offline (falhou — tocar p/ tentar)"
            else -> "Voz offline"
        }
        return listOf(
            Step(Icons.Filled.Key, "Cérebro (IA)", "Cole a chave da IA logo abaixo", brainConfigured()) {},
            Step(Icons.Filled.Mic, "Permissões", "Microfone, contatos, ligação, SMS, agenda e local", missing.isEmpty()) {
                launcher.launch(missing.toTypedArray())
            },
            Step(Icons.Filled.PictureInPicture, "Aparecer sobre apps", "Mostra o Jarvis por cima de qualquer tela", Settings.canDrawOverlays(this)) {
                open(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
            },
            Step(Icons.Filled.TouchApp, "Acessibilidade", "Para tocar em botões (play, enviar)", NeroAccessibilityService.isOn) {
                open(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            },
            Step(Icons.Filled.Notifications, "Ler notificações", "Para ler e responder notificações por voz", NeroNotificationListener.isEnabled(this)) {
                open(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
            },
            Step(Icons.Filled.PowerSettingsNew, "Assistente padrão", "Segurar o power chama o Jarvis", isDefaultAssistant()) {
                open(Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS)).onFailure { open(Intent(Settings.ACTION_VOICE_INPUT_SETTINGS)) }
            },
            Step(Icons.Filled.BatteryChargingFull, "Bateria sem restrição", "Para não ser fechado em segundo plano", ignoringBattery()) {
                open(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName")))
            },
            Step(Icons.Filled.CloudDownload, modelTitle, "Para ouvir \"Jarvis\" sem internet (~32 MB)", model is VoskEngine.ModelState.Ready) {
                if (model !is VoskEngine.ModelState.Downloading) lifecycleScope.launch { NeroApp.vosk.downloadModel() }
            },
        )
    }

    @Composable
    private fun SettingsTab(tick: Int) {
        val steps = setupSteps(tick)
        val done = steps.count { it.done }
        val wakeRunning by WakeWordService.running.collectAsState()
        val model by NeroApp.vosk.state.collectAsState()

        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            PageTitle("Ajustes", if (done == steps.size) "Tudo pronto ✓" else "$done de ${steps.size} itens prontos")

            // Configuração
            SectionCard {
                SectionLabel("Configuração")
                LinearProgressIndicator(
                    progress = { done / steps.size.toFloat() },
                    modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp).height(6.dp).clip(RoundedCornerShape(50)),
                    color = if (done == steps.size) Ok else Sky, trackColor = Surface2,
                )
                steps.forEach { s -> StepRow(s) }
            }

            BrainSection()

            SectionCard {
                SectionLabel("Painel visual")
                Text("Transparência do retículo", color = Color.White, fontSize = 14.sp)
                var reticleOpacity by remember { mutableFloatStateOf(NeroApp.settings.reticleOpacity) }
                Slider(
                    value = reticleOpacity,
                    onValueChange = {
                        reticleOpacity = it
                        NeroApp.settings.reticleOpacity = it
                    },
                    valueRange = 0.1f..1f,
                    colors = SliderDefaults.colors(thumbColor = Color(0xFFFFC46B), activeTrackColor = Color(0xFFFFC46B)),
                )
                Text("${(reticleOpacity * 100).toInt()}%", color = Muted, fontSize = 12.sp)
                Spacer(Modifier.height(8.dp))
                Text("Cor dos micro-binários flutuantes", color = Color.White, fontSize = 14.sp)
                var binaryColor by remember { mutableStateOf(NeroApp.settings.overlayBinaryColor) }
                val colorOptions = listOf(
                    Triple("amber", "Amarelo", Color(0xFFFFC46B)),
                    Triple("green", "Verde", Color(0xFF55E68A)),
                    Triple("blue", "Azul", Color(0xFF62B6FF)),
                    Triple("red", "Vermelho", Color(0xFFFF6262)),
                )
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    colorOptions.forEach { (key, label, tint) ->
                        FilterChip(
                            selected = binaryColor == key,
                            onClick = {
                                binaryColor = key
                                NeroApp.settings.overlayBinaryColor = key
                            },
                            label = { Text(label) },
                            leadingIcon = { Box(Modifier.size(9.dp).background(tint, CircleShape)) },
                        )
                    }
                }
            }

            // Voz
            SectionCard {
                SectionLabel("Voz")
                val s = NeroApp.settings
                ToggleRow(
                    Icons.Filled.RecordVoiceOver, "Ativar dizendo \"${s.wakeWord}\"",
                    "Reconhecido no celular, sem internet", wakeRunning,
                    enabled = model is VoskEngine.ModelState.Ready && has(Manifest.permission.RECORD_AUDIO),
                ) { on ->
                    NeroPower.setAwake(this@MainActivity, on)?.let { Toast.makeText(this@MainActivity, it, Toast.LENGTH_LONG).show() }
                }
                var greet by remember { mutableStateOf(s.greetOnWake) }
                ToggleRow(Icons.Filled.WavingHand, "Responder \"Pode falar, tô aqui\"", "Desligado: só um bip", greet) {
                    greet = it; s.greetOnWake = it
                }
                var gstt by remember { mutableStateOf(s.geminiStt) }
                ToggleRow(Icons.Filled.Translate, "Entender português + inglês", "Transcreve com o Gemini (nomes de músicas certinhos)", gstt) {
                    gstt = it; s.geminiStt = it
                }
                var alerts by remember { mutableStateOf(s.spokenAlertsEnabled) }
                ToggleRow(
                    Icons.Filled.VolumeUp,
                    "Avisos falados do celular",
                    "Bateria, carregador, Wi-Fi e novas notificações; requer voz pt-BR offline instalada.",
                    alerts,
                ) { alerts = it; s.spokenAlertsEnabled = it }
                Text("Reconhecedor atual: ${NeroApp.speech.engineName()}", color = Muted, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp))
            }
            Spacer(Modifier.height(12.dp))
        }
    }

    @Composable
    private fun StepRow(s: Step) {
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                .clickable(enabled = !s.done) { s.action() }.padding(vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier.size(36.dp).background(if (s.done) Ok.copy(alpha = 0.15f) else Surface2, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(if (s.done) Icons.Filled.Check else s.icon, null, tint = if (s.done) Ok else Sky, modifier = Modifier.size(18.dp))
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(s.title, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                Text(s.why, color = Muted, fontSize = 12.sp)
            }
            if (!s.done) Text("Ativar", color = Sky, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        }
    }

    @Composable
    private fun BrainSection() {
        val s = NeroApp.settings
        var provider by remember { mutableStateOf(s.provider) }
        var key by remember(provider) { mutableStateOf(s.apiKey) }
        var url by remember(provider) { mutableStateOf(s.baseUrl) }
        var model by remember(provider) { mutableStateOf(s.model) }
        var wake by remember { mutableStateOf(s.wakeWord) }
        var showKey by remember { mutableStateOf(false) }
        var advanced by remember { mutableStateOf(false) }
        var status by remember { mutableStateOf<Pair<Boolean, String>?>(null) }
        var testing by remember { mutableStateOf(false) }
        val scope = rememberCoroutineScope()

        fun save() {
            s.apiKey = key; s.model = model; s.baseUrl = url
            val wakeChanged = wake.trim().lowercase() != s.wakeWord
            s.wakeWord = wake
            if (wakeChanged && WakeWordService.running.value) {
                WakeWordService.stop(this@MainActivity); WakeWordService.start(this@MainActivity)
            }
        }

        SectionCard {
            SectionLabel("Cérebro (IA)")
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Provider.entries.forEach { p ->
                    FilterChip(
                        selected = provider == p,
                        onClick = { s.provider = p; provider = p; status = null },
                        label = { Text(when (p) { Provider.GEMINI -> "Gemini"; Provider.ANTHROPIC -> "Claude"; Provider.OPENAI_COMPAT -> "Hermes / outro" }) },
                        colors = FilterChipDefaults.filterChipColors(selectedContainerColor = Sky, selectedLabelColor = Bg),
                    )
                }
            }
            OutlinedTextField(
                key, { key = it; status = null }, Modifier.fillMaxWidth(),
                label = { Text(if (provider == Provider.OPENAI_COMPAT) "Chave (opcional)" else "Chave da API") },
                singleLine = true, shape = RoundedCornerShape(14.dp),
                visualTransformation = if (showKey) VisualTransformation.None else PasswordVisualTransformation(),
                trailingIcon = {
                    IconButton(onClick = { showKey = !showKey }) {
                        Icon(if (showKey) Icons.Filled.VisibilityOff else Icons.Filled.Visibility, "Mostrar", tint = Muted)
                    }
                },
            )
            if (provider == Provider.GEMINI) {
                Text(
                    "Chave grátis em aistudio.google.com/apikey",
                    color = Sky, fontSize = 12.sp,
                    modifier = Modifier.padding(top = 4.dp).clickable { open(Intent(Intent.ACTION_VIEW, Uri.parse("https://aistudio.google.com/apikey"))) },
                )
            }

            TextButton(onClick = { advanced = !advanced }) {
                Icon(if (advanced) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore, null)
                Text("Avançado")
            }
            AnimatedVisibility(advanced) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(model, { model = it }, Modifier.fillMaxWidth(), label = { Text("Modelo") }, singleLine = true, shape = RoundedCornerShape(14.dp))
                    OutlinedTextField(url, { url = it }, Modifier.fillMaxWidth(), label = { Text("URL base") }, singleLine = true, shape = RoundedCornerShape(14.dp))
                    OutlinedTextField(wake, { wake = it }, Modifier.fillMaxWidth(), label = { Text("Palavra de ativação") }, singleLine = true, shape = RoundedCornerShape(14.dp))
                    if (provider == Provider.OPENAI_COMPAT) Text(
                        "Hermes Agent: rode `hermes gateway` com API_SERVER_ENABLED=true e use http://IP-do-servidor:8642/v1/ (só na rede local/VPN).",
                        color = Muted, fontSize = 12.sp,
                    )
                }
            }

            Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(onClick = { save(); status = true to "Salvo" }, modifier = Modifier.weight(1f), shape = RoundedCornerShape(14.dp)) {
                    Text("Salvar")
                }
                OutlinedButton(
                    onClick = {
                        save(); testing = true; status = null
                        scope.launch {
                            status = try {
                                withContext(Dispatchers.IO) {
                                    LlmClient.from(s).chat(listOf(ChatMsg.User("Responda só: ok")), emptyList())
                                }
                                true to "Conectado ✓"
                            } catch (e: Exception) {
                                false to (e.message?.take(90) ?: "Falhou")
                            }
                            testing = false
                        }
                    },
                    modifier = Modifier.weight(1f), shape = RoundedCornerShape(14.dp), enabled = !testing,
                ) {
                    if (testing) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp) else Text("Testar conexão")
                }
            }
            status?.let { (ok, msg) ->
                Text(msg, color = if (ok) Ok else Crimson, fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp))
            }
        }
    }

    // ================================================================ Componentes

    @Composable
    private fun PageTitle(title: String, subtitle: String) {
        Column(Modifier.padding(top = 8.dp, bottom = 4.dp)) {
            Text(title, fontSize = 28.sp, fontWeight = FontWeight.Bold, color = Color.White)
            Text(subtitle, color = Muted, fontSize = 14.sp)
        }
    }

    @Composable
    private fun SectionLabel(text: String) {
        Text(text.uppercase(), color = Muted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.sp)
    }

    @Composable
    private fun SectionCard(content: @Composable ColumnScope.() -> Unit) {
        Card(
            Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = Surface1),
        ) { Column(Modifier.padding(16.dp), content = content) }
    }

    @Composable
    private fun ToggleRow(
        icon: ImageVector, title: String, subtitle: String, checked: Boolean,
        enabled: Boolean = true, onChange: (Boolean) -> Unit,
    ) {
        Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, tint = Sky, modifier = Modifier.size(22.dp))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(title, color = Color.White, fontSize = 15.sp)
                Text(subtitle, color = Muted, fontSize = 12.sp)
            }
            Switch(
                checked = checked, onCheckedChange = onChange, enabled = enabled,
                colors = SwitchDefaults.colors(checkedTrackColor = Sky, checkedThumbColor = Bg),
            )
        }
    }
}
