package dev.logros.android

import android.app.Presentation
import android.content.Context
import android.hardware.display.DisplayManager
import android.os.Bundle
import android.view.Display
import android.view.WindowManager
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.ComposeView
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import dev.logros.core.log.AppLog
import dev.logros.ui.secondary.CompanionContent
import dev.logros.ui.secondary.CompanionScreen
import kotlinx.coroutines.flow.MutableStateFlow

internal class SecondaryDisplay(private val activity: MainActivity) : DisplayManager.DisplayListener {
    private val manager = activity.getSystemService(DisplayManager::class.java)
    private val preferences = activity.getPreferences(Context.MODE_PRIVATE)
    val enabled = MutableStateFlow(preferences.getBoolean(ENABLED_KEY, true))
    val available = MutableStateFlow(false)
    val showing = MutableStateFlow(false)
    val content = MutableStateFlow(CompanionContent())
    private var presentation: CompanionPresentation? = null
    private var started = false

    fun start() {
        started = true
        manager.registerDisplayListener(this, null)
        refresh()
    }

    fun stop() {
        started = false
        manager.unregisterDisplayListener(this)
        close()
    }

    fun setEnabled(value: Boolean) {
        preferences.edit().putBoolean(ENABLED_KEY, value).apply()
        enabled.value = value
        refresh()
    }

    override fun onDisplayAdded(displayId: Int) = refresh()
    override fun onDisplayChanged(displayId: Int) = refresh()
    override fun onDisplayRemoved(displayId: Int) = refresh()

    private fun refresh() {
        if (!started) return
        val mainId = activity.window.decorView.display?.displayId ?: Display.DEFAULT_DISPLAY
        val target = manager.getDisplays(DisplayManager.DISPLAY_CATEGORY_PRESENTATION).firstOrNull {
            it.displayId != mainId && it.isValid && it.state != Display.STATE_OFF
        }
        available.value = target != null
        if (enabled.value && target != null && presentation?.display?.displayId == target.displayId &&
            presentation?.isShowing == true
        ) return
        close()
        if (!enabled.value || target == null) return
        try {
            val panel = CompanionPresentation(activity, target, content)
            panel.setOnDismissListener {
                if (presentation === panel) {
                    presentation = null
                    showing.value = false
                }
            }
            panel.show()
            presentation = panel
            showing.value = true
        } catch (e: WindowManager.InvalidDisplayException) {
            // La pantalla puede desaparecer entre getDisplays y show.
            AppLog.warn("display", "No se pudo abrir la pantalla secundaria: ${e.message}")
        } catch (e: SecurityException) {
            AppLog.warn("display", "Android no permite abrir la pantalla secundaria: ${e.message}")
        }
    }

    private fun close() {
        val panel = presentation
        presentation = null
        showing.value = false
        content.value = CompanionContent()
        panel?.dismiss()
    }

    private companion object {
        const val ENABLED_KEY = "secondary_display_enabled"
    }
}

private class CompanionPresentation(
    private val host: MainActivity,
    display: Display,
    private val content: MutableStateFlow<CompanionContent>,
) : Presentation(host, display, android.R.style.Theme_Material_NoActionBar_Fullscreen) {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Mantiene el mando en la actividad principal. La pantalla auxiliar admite desplazamiento táctil.
        window?.addFlags(WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE)
        window?.setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT)
        setContentView(ComposeView(context).apply {
            setViewTreeLifecycleOwner(host)
            setViewTreeSavedStateRegistryOwner(host)
            setContent {
                val state by content.collectAsState()
                CompanionScreen(state)
            }
        })
    }
}
