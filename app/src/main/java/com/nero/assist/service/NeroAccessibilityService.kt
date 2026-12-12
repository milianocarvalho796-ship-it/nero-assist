package com.nero.assist.service

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.graphics.Rect
import android.os.Bundle
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import java.util.ArrayDeque
import kotlinx.coroutines.delay

/**
 * "Mãos" do Jarvis: lê a árvore da tela e executa toques/digitação em qualquer app.
 * O usuário precisa ativar manualmente em Configurações > Acessibilidade.
 */
class NeroAccessibilityService : AccessibilityService() {

    companion object {
        @Volatile var instance: NeroAccessibilityService? = null
            private set
        val isOn get() = instance != null
    }

    @Volatile var currentPackage: String? = null
        private set

    private val nodeMap = mutableMapOf<Int, AccessibilityNodeInfo>()

    override fun onServiceConnected() { instance = this }
    override fun onDestroy() { instance = null; super.onDestroy() }
    override fun onInterrupt() {}

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event?.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            event.packageName?.toString()?.let { if (it != packageName) currentPackage = it }
        }
    }

    // ---------- Leitura da tela ----------

    /** Representação compacta da tela para o LLM. Os números entre colchetes são usados em tap/type_text. */
    @Synchronized
    fun dumpScreen(maxNodes: Int = 150): String {
        nodeMap.clear()
        val root = rootInActiveWindow ?: return "Não consegui ler a tela (nenhuma janela ativa)."
        val sb = StringBuilder("App: ${root.packageName}\n")
        var counter = 0
        val pending = ArrayDeque<Pair<AccessibilityNodeInfo, Int>>()
        pending.add(root to 0)
        var visited = 0
        while (pending.isNotEmpty() && counter < maxNodes && visited < 600) {
            val (n, depth) = pending.removeFirst()
            visited++
            if (!n.isVisibleToUser) continue
            val text = n.text?.toString()?.trim().orEmpty()
            val desc = n.contentDescription?.toString()?.trim().orEmpty()
            val hint = n.hintText?.toString()?.trim().orEmpty()
            val interesting = text.isNotEmpty() || desc.isNotEmpty() || n.isClickable || n.isEditable || n.isScrollable
            if (interesting) {
                val id = ++counter
                nodeMap[id] = n
                val bounds = Rect().also(n::getBoundsInScreen)
                val cls = n.className?.toString()?.substringAfterLast('.') ?: "View"
                val flags = buildList {
                    if (n.isClickable) add("clicável")
                    if (n.isEditable) add("editável")
                    if (n.isScrollable) add("rolável")
                    if (n.isChecked) add("marcado")
                    if (!n.isEnabled) add("desabilitado")
                }.joinToString(",")
                val vid = n.viewIdResourceName?.substringAfter(":id/")?.let { " #$it" } ?: ""
                sb.append("  ".repeat(minOf(depth, 6)))
                    .append("[$id] $cls$vid")
                    .append(if (text.isNotEmpty()) " \"${text.take(80)}\"" else "")
                    .append(if (desc.isNotEmpty() && desc != text) " (desc: ${desc.take(60)})" else "")
                    .append(if (hint.isNotEmpty() && text.isEmpty()) " (dica: ${hint.take(40)})" else "")
                    .append(if (flags.isNotEmpty()) " {$flags}" else "")
                    .append(" @(${bounds.centerX()},${bounds.centerY()})")
                    .append('\n')
            }
            for (i in 0 until n.childCount) n.getChild(i)?.let { pending.add(it to depth + 1) }
        }
        if (counter >= maxNodes || visited >= 600) sb.append("... (tela truncada)\n")
        return sb.toString()
    }

    @Synchronized
    fun labelOf(id: Int): String? = nodeMap[id]?.takeIf { it.refresh() && it.isVisibleToUser }?.let {
        listOfNotNull(it.text?.toString(), it.contentDescription?.toString(), it.viewIdResourceName)
            .joinToString(" ")
    }

    // ---------- Ações ----------

    @Synchronized
    fun click(id: Int): Boolean {
        val node = nodeMap[id]?.takeIf { it.refresh() && it.isVisibleToUser } ?: return false
        return clickNode(node)
    }

    @Synchronized
    fun labelForText(query: String): String? = findTextNode(query)?.let(::nodeLabel)

    /** Localiza o rótulo na árvore atual, sem depender de um id possivelmente desatualizado. */
    @Synchronized
    fun clickByText(query: String): Boolean {
        val node = findTextNode(query) ?: return false
        return clickNode(node)
    }

    private fun clickNode(node: AccessibilityNodeInfo): Boolean {
        var n: AccessibilityNodeInfo? = node
        while (n != null) {
            if (n.isClickable && n.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return true
            n = n.parent
        }
        return tapAt(node)
    }

    private fun findTextNode(query: String): AccessibilityNodeInfo? {
        val needle = query.trim()
        if (needle.isEmpty()) return null
        val root = rootInActiveWindow ?: return null
        val pending = ArrayDeque<AccessibilityNodeInfo>()
        pending.add(root)
        var partial: AccessibilityNodeInfo? = null
        var exact: AccessibilityNodeInfo? = null
        var partialClickable: AccessibilityNodeInfo? = null
        var visited = 0
        while (pending.isNotEmpty() && visited < 600) {
            val node = pending.removeFirst()
            visited++
            if (node.isVisibleToUser) {
                val label = listOfNotNull(
                    node.text?.toString(),
                    node.contentDescription?.toString(),
                    node.hintText?.toString(),
                ).firstOrNull { it.isNotBlank() }
                if (label != null) {
                    if (label.equals(needle, ignoreCase = true)) {
                        if (hasClickableAncestor(node)) return node
                        if (exact == null) exact = node
                    } else if (label.contains(needle, ignoreCase = true)) {
                        if (partial == null) partial = node
                        if (partialClickable == null && hasClickableAncestor(node)) partialClickable = node
                    }
                }
                for (i in 0 until node.childCount) node.getChild(i)?.let(pending::add)
            }
        }
        return exact ?: partialClickable ?: partial
    }

    private fun hasClickableAncestor(node: AccessibilityNodeInfo): Boolean {
        var current: AccessibilityNodeInfo? = node
        while (current != null) {
            if (current.isClickable) return true
            current = current.parent
        }
        return false
    }

    private fun nodeLabel(node: AccessibilityNodeInfo): String =
        listOfNotNull(node.text?.toString(), node.contentDescription?.toString(), node.hintText?.toString())
            .firstOrNull { it.isNotBlank() }.orEmpty()

    @Synchronized
    fun setText(id: Int, text: String): Boolean {
        val node = nodeMap[id]?.takeIf { it.refresh() && it.isVisibleToUser } ?: return false
        node.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        }
        return node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
    }

    fun scroll(forward: Boolean): Boolean {
        val root = rootInActiveWindow ?: return false
        val target = findFirst(root) { it.isScrollable && it.isVisibleToUser } ?: return swipe(forward)
        return target.performAction(
            if (forward) AccessibilityNodeInfo.ACTION_SCROLL_FORWARD else AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD,
        )
    }

    fun global(action: Int) = performGlobalAction(action)

    /** Espera um botão aparecer (por id de view ou texto/descrição) e clica nele. */
    suspend fun waitAndClick(
        viewIds: List<String> = emptyList(),
        labels: List<String> = emptyList(),
        timeoutMs: Long = 7000,
    ): Boolean {
        val end = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < end) {
            val root = rootInActiveWindow
            if (root != null) {
                val node = viewIds.firstNotNullOfOrNull { vid ->
                    root.findAccessibilityNodeInfosByViewId(vid)?.firstOrNull { it.isVisibleToUser }
                } ?: labels.firstNotNullOfOrNull { label ->
                    findFirst(root) {
                        it.isVisibleToUser && (it.text?.toString().equals(label, true) ||
                            it.contentDescription?.toString().equals(label, true))
                    }
                }
                if (node != null) {
                    var n: AccessibilityNodeInfo? = node
                    while (n != null) {
                        if (n.isClickable && n.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return true
                        n = n.parent
                    }
                    if (tapAt(node)) return true
                }
            }
            delay(350)
        }
        return false
    }

    /** Espera aparecer um nó que satisfaça [pred] e clica nele (ou no ancestral clicável). */
    suspend fun waitAndClickWhere(timeoutMs: Long = 7000, pred: (AccessibilityNodeInfo) -> Boolean): Boolean {
        val end = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < end) {
            val node = rootInActiveWindow?.let { r -> findFirst(r) { it.isVisibleToUser && pred(it) } }
            if (node != null) {
                var n: AccessibilityNodeInfo? = node
                while (n != null) {
                    if (n.isClickable && n.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return true
                    n = n.parent
                }
                if (tapAt(node)) return true
            }
            delay(300)
        }
        return false
    }

    // ---------- util ----------

    private fun findFirst(n: AccessibilityNodeInfo?, pred: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo? {
        if (n == null) return null
        val pending = ArrayDeque<AccessibilityNodeInfo>()
        pending.add(n)
        var visited = 0
        while (pending.isNotEmpty() && visited < 600) {
            val current = pending.removeFirst()
            visited++
            if (pred(current)) return current
            for (i in 0 until current.childCount) current.getChild(i)?.let(pending::add)
        }
        return null
    }

    private fun tapAt(node: AccessibilityNodeInfo): Boolean {
        val r = Rect(); node.getBoundsInScreen(r)
        if (r.isEmpty) return false
        val path = Path().apply { moveTo(r.exactCenterX(), r.exactCenterY()) }
        return dispatchGesture(
            GestureDescription.Builder().addStroke(GestureDescription.StrokeDescription(path, 0, 60)).build(),
            null, null,
        )
    }

    private fun swipe(forward: Boolean): Boolean {
        val dm = resources.displayMetrics
        val x = dm.widthPixels / 2f
        val (y1, y2) = if (forward) dm.heightPixels * 0.75f to dm.heightPixels * 0.3f
        else dm.heightPixels * 0.3f to dm.heightPixels * 0.75f
        val path = Path().apply { moveTo(x, y1); lineTo(x, y2) }
        return dispatchGesture(
            GestureDescription.Builder().addStroke(GestureDescription.StrokeDescription(path, 0, 300)).build(),
            null, null,
        )
    }
}
