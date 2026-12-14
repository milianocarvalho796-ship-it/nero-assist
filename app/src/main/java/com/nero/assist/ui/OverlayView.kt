package com.nero.assist.ui

import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import com.nero.assist.NeroApp
import com.nero.assist.agent.AssistantController
import com.nero.assist.agent.Phase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** Compact conversation card plus passive, touch-through binary decoration. */
class OverlayView(private val context: Context, private val controller: AssistantController) {

    private val wm = context.getSystemService(WindowManager::class.java)
    private var root: View? = null
    private var binaryView: View? = null
    private var handleView: View? = null
    private var closeView: View? = null
    private var confirmationViews = emptyList<View>()
    private var confirmationButtons = emptyList<View>()
    private var confirmationParams = emptyList<WindowManager.LayoutParams>()
    private var collapsed = false
    private var confirming = false
    private var collectJob: Job? = null
    private val scope = CoroutineScope(Dispatchers.Main)

    private lateinit var status: TextView
    private lateinit var body: TextView
    fun canShow() = Settings.canDrawOverlays(context)

    fun show() {
        if (root != null || !canShow()) return
        val dp = context.resources.displayMetrics.density
        fun px(v: Int) = (v * dp).toInt()

        status = TextView(context).apply {
            setTextColor(Color.parseColor("#FFFFC46B"))
            textSize = 12f
            typeface = Typeface.DEFAULT_BOLD
        }
        body = TextView(context).apply {
            setTextColor(Color.WHITE)
            textSize = 15f
            maxLines = 4
            setPadding(0, px(5), 0, 0)
        }
        fun btn(label: String, bg: String, onClick: () -> Unit) = Button(context).apply {
            text = label
            setTextColor(Color.WHITE)
            isAllCaps = false
            textSize = 14f
            background = GradientDrawable().apply {
                cornerRadius = px(18).toFloat()
                setColor(Color.parseColor(bg))
            }
            setOnClickListener { onClick() }
        }
        val confirmationButtons = listOf(
            btn("Sim", "#A97819") { controller.answerConfirmation(true) },
            btn("Não", "#18333D") { controller.answerConfirmation(false) },
        )
        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(status, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        }
        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(px(14), px(10), px(14), px(12))
            background = GradientDrawable().apply {
                cornerRadius = px(18).toFloat()
                setColor(Color.parseColor("#C7101B22"))
                setStroke(px(1), Color.parseColor("#A6D99A42"))
            }
            elevation = px(8).toFloat()
            addView(header)
            addView(body)
        }
        val cardParams = WindowManager.LayoutParams(
            px(300),
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.BOTTOM or Gravity.END
            x = px(12)
            y = px(20)
        }
        val binary = TextView(context).apply {
            text = "01 10 01 10"
            textSize = 11f
            typeface = Typeface.MONOSPACE
            alpha = 0.72f
            setTextColor(binaryColor())
            gravity = Gravity.CENTER
        }
        val binaryParams = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            px(30),
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.END
            x = px(12)
            y = px(12)
        }
        val handle = TextView(context).apply {
            text = "−"
            textSize = 20f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                cornerRadius = px(16).toFloat()
                setColor(Color.parseColor("#E61A232A"))
                setStroke(px(1), Color.parseColor("#A6D99A42"))
            }
            contentDescription = "Recolher ou expandir Jarvis"
            setOnClickListener {
                if (confirming) {
                    controller.cancel()
                    hide()
                } else setCollapsed(!collapsed)
            }
        }
        val handleParams = WindowManager.LayoutParams(
            px(34),
            px(30),
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.END
            x = px(88)
            y = px(12)
        }
        val close = TextView(context).apply {
            text = "×"
            textSize = 18f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                cornerRadius = px(16).toFloat()
                setColor(Color.parseColor("#E61A232A"))
                setStroke(px(1), Color.parseColor("#705A6268"))
            }
            contentDescription = "Fechar conversa"
            setOnClickListener { controller.cancel(); hide() }
        }
        val closeParams = WindowManager.LayoutParams(
            px(30),
            px(30),
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.END
            x = px(130)
            y = px(12)
        }
        val confirmationParams = confirmationButtons.mapIndexed { index, _ ->
            WindowManager.LayoutParams(
                px(138),
                px(40),
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT,
            ).apply {
                gravity = Gravity.BOTTOM or Gravity.END
                x = px(if (index == 0) 12 else 158)
                y = px(20)
            }
        }

        try {
            wm.addView(binary, binaryParams)
            binaryView = binary
            wm.addView(handle, handleParams)
            handleView = handle
            wm.addView(close, closeParams)
            closeView = close
            wm.addView(card, cardParams)
            root = card
            this.confirmationButtons = confirmationButtons
            this.confirmationParams = confirmationParams
            collectJob = scope.launch { controller.state.collect { render(it) } }
        } catch (e: WindowManager.BadTokenException) {
            removeViews()
            throw e
        } catch (e: SecurityException) {
            removeViews()
            throw e
        }
    }

    private fun binaryColor(): Int = when (NeroApp.settings.overlayBinaryColor) {
        "green" -> Color.parseColor("#FF55E68A")
        "blue" -> Color.parseColor("#FF62B6FF")
        "red" -> Color.parseColor("#FFFF6262")
        else -> Color.parseColor("#FFFFC46B")
    }

    private fun setCollapsed(value: Boolean) {
        collapsed = value
        root?.visibility = if (value) View.GONE else View.VISIBLE
        (handleView as? TextView)?.text = if (value) "+" else "−"
    }

    private fun render(s: com.nero.assist.agent.UiState) {
        confirming = s.phase == Phase.CONFIRMING
        (handleView as? TextView)?.apply {
            text = if (confirming) "×" else if (collapsed) "+" else "−"
            contentDescription = if (confirming) "Cancelar confirmação" else "Recolher ou expandir Jarvis"
        }
        status.text = when (s.phase) {
            Phase.LISTENING -> "● Ouvindo"
            Phase.THINKING -> s.status.ifBlank { "Pensando…" }
            Phase.SPEAKING -> "Jarvis · falando"
            Phase.CONFIRMING -> "Confirmação"
            Phase.IDLE -> "Jarvis"
        }
        body.text = when {
            s.phase == Phase.CONFIRMING -> s.confirmPrompt ?: ""
            s.partial.isNotBlank() -> s.partial
            else -> s.lines.lastOrNull()?.text ?: "Pode falar…"
        }
        if (s.phase == Phase.CONFIRMING && confirmationViews.isEmpty()) {
            try {
                confirmationButtons.zip(confirmationParams).forEach { (button, params) ->
                    wm.addView(button, params)
                    confirmationViews = confirmationViews + button
                }
                root?.post {
                    val cardHeight = root?.height ?: return@post
                    val margin = (28 * context.resources.displayMetrics.density).toInt()
                    confirmationButtons.zip(confirmationParams).forEach { (button, params) ->
                        if (button in confirmationViews) {
                            params.y = cardHeight + margin
                            wm.updateViewLayout(button, params)
                        }
                    }
                }
            } catch (e: WindowManager.BadTokenException) {
                removeConfirmationViews()
                throw e
            } catch (e: SecurityException) {
                removeConfirmationViews()
                throw e
            }
        } else if (s.phase != Phase.CONFIRMING && confirmationViews.isNotEmpty()) {
            removeConfirmationViews()
        }
    }

    fun hide() {
        collectJob?.cancel()
        collectJob = null
        removeViews()
    }

    private fun removeViews() {
        listOfNotNull(root, handleView, closeView, binaryView).plus(confirmationViews).forEach { view ->
            if (view.isAttachedToWindow) wm.removeView(view)
        }
        root = null
        handleView = null
        closeView = null
        binaryView = null
        confirmationButtons = emptyList()
        confirmationParams = emptyList()
        confirmationViews = emptyList()
        collapsed = false
        confirming = false
    }

    private fun removeConfirmationViews() {
        confirmationViews.forEach { view -> if (view.isAttachedToWindow) wm.removeView(view) }
        confirmationViews = emptyList()
    }
}
