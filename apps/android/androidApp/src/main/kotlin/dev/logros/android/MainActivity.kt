package dev.logros.android

import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.core.view.WindowCompat
import dev.logros.core.log.AppLog
import dev.logros.android.widget.pinHomeWidget
import dev.logros.android.widget.previewsDue
import dev.logros.android.widget.scheduleWidgetRefresh
import dev.logros.android.widget.widgetDestination
import dev.logros.ui.AppRoot
import dev.logros.ui.secondary.CompanionSettings
import dev.logros.ui.input.Trigger
import dev.logros.ui.input.TriggerEdge
import dev.logros.ui.input.TriggerKeys
import dev.logros.ui.nav.Dest
import kotlinx.coroutines.flow.MutableStateFlow
import java.util.concurrent.atomic.AtomicBoolean

class MainActivity : ComponentActivity() {
    private val triggerKeys = TriggerKeys()
    private val triggerDownTime = mutableMapOf<Trigger, Long>()
    private val widgetRoute = MutableStateFlow<Dest?>(null)
    private lateinit var secondaryDisplay: SecondaryDisplay

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        secondaryDisplay = SecondaryDisplay(this)
        if (savedInstanceState == null) widgetRoute.value = intent.widgetDestination()
        setContent {
            val crashNotice by crashNoticeState.collectAsState()
            val widgetDestination by widgetRoute.collectAsState()
            val secondaryEnabled by secondaryDisplay.enabled.collectAsState()
            val secondaryAvailable by secondaryDisplay.available.collectAsState()
            val secondaryShowing by secondaryDisplay.showing.collectAsState()
            AppRoot(
                crashNotice = crashNotice,
                onDismissCrashNotice = { crashNoticeState.value = false },
                widgetDestination = widgetDestination,
                onWidgetDestinationHandled = { widgetRoute.compareAndSet(it, null) },
                onPinWidget = { pinHomeWidget(this, it) },
                companionSettings = CompanionSettings(
                    secondaryEnabled, secondaryAvailable, secondaryShowing, secondaryDisplay::setEnabled,
                ),
                onCompanionContent = if (secondaryShowing) { content -> secondaryDisplay.content.value = content } else null,
                onThemeChanged = { dark ->
                    WindowCompat.getInsetsController(window, window.decorView).apply {
                        isAppearanceLightStatusBars = !dark
                        isAppearanceLightNavigationBars = !dark
                    }
                },
            )
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        widgetRoute.value = intent.widgetDestination()
    }

    override fun onStart() {
        super.onStart()
        secondaryDisplay.start()
        if (previewsDue(this)) scheduleWidgetRefresh(this)
        val crashed = AppLog.beginSession()
        if (firstStartDone.compareAndSet(false, true) && crashed) {
            crashNoticeState.value = true
        }
    }

    override fun onStop() {
        secondaryDisplay.stop()
        AppLog.flush()
        AppLog.endSession()
        super.onStop()
    }

    /**
     * El botón A del mando actúa como confirmar (DPAD_CENTER) en toda la app; acción y repetición se conservan.
     * B (atrás de la app) e Y (sincronizar) llegan a Compose pero nunca a la traducción del sistema (Generic.kcm): sin
     * consumir, Android los convierte en BACK y, en la raíz o sin nada enfocado, cerrarían la app.
     */
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val trigger = when (event.keyCode) {
            KeyEvent.KEYCODE_BUTTON_L2 -> Trigger.L2
            KeyEvent.KEYCODE_BUTTON_R2 -> Trigger.R2
            else -> null
        }
        if (trigger != null) {
            val duplicate = triggerKeys.onKey(event.deviceId, trigger)
            // La tecla real que llega tras un DOWN ya sintetizado por el eje se consume; el UP siempre pasa.
            if (duplicate && event.action == KeyEvent.ACTION_DOWN) return true
        }
        if (event.keyCode == KeyEvent.KEYCODE_BUTTON_B || event.keyCode == KeyEvent.KEYCODE_BUTTON_Y) {
            super.dispatchKeyEvent(event)
            return true
        }
        if (event.keyCode == KeyEvent.KEYCODE_BUTTON_A) {
            return super.dispatchKeyEvent(
                KeyEvent(
                    event.downTime, event.eventTime, event.action, KeyEvent.KEYCODE_DPAD_CENTER,
                    event.repeatCount, event.metaState, event.deviceId, event.scanCode, event.flags, event.source,
                ),
            )
        }
        return super.dispatchKeyEvent(event)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (!hasFocus) triggerKeys.reset()
    }

    /** Los gatillos analógicos (sin tecla real) se convierten en L2/R2; el movimiento no se consume. */
    override fun dispatchGenericMotionEvent(event: MotionEvent): Boolean {
        if (event.source and InputDevice.SOURCE_JOYSTICK == InputDevice.SOURCE_JOYSTICK &&
            event.actionMasked == MotionEvent.ACTION_MOVE
        ) {
            val l2 = maxOf(event.getAxisValue(MotionEvent.AXIS_LTRIGGER), event.getAxisValue(MotionEvent.AXIS_BRAKE))
            val r2 = maxOf(event.getAxisValue(MotionEvent.AXIS_RTRIGGER), event.getAxisValue(MotionEvent.AXIS_GAS))
            emitTrigger(event.deviceId, Trigger.L2, KeyEvent.KEYCODE_BUTTON_L2, l2)
            emitTrigger(event.deviceId, Trigger.R2, KeyEvent.KEYCODE_BUTTON_R2, r2)
        }
        return super.dispatchGenericMotionEvent(event)
    }

    private fun emitTrigger(device: Int, trigger: Trigger, keyCode: Int, value: Float) {
        val edge = triggerKeys.onAxis(device, trigger, value) ?: return
        val now = SystemClock.uptimeMillis()
        val action = if (edge == TriggerEdge.DOWN) KeyEvent.ACTION_DOWN else KeyEvent.ACTION_UP
        if (edge == TriggerEdge.DOWN) triggerDownTime[trigger] = now
        val downTime = triggerDownTime[trigger] ?: now
        super.dispatchKeyEvent(
            KeyEvent(downTime, now, action, keyCode, 0, 0, device, 0, 0, InputDevice.SOURCE_GAMEPAD),
        )
    }

    private companion object {
        val firstStartDone = AtomicBoolean(false)
        val crashNoticeState = MutableStateFlow(false)
    }
}
