package dev.logros.ui.shell

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.unit.dp
import dev.logros.core.model.Platform
import dev.logros.ui.components.LocalWindowHasFocus
import dev.logros.ui.design.LogrosBackground
import dev.logros.ui.input.Hint
import dev.logros.ui.nav.Section
import dev.logros.ui.theme.LogrosColors
import dev.logros.ui.theme.LogrosTheme
import dev.logros.ui.theme.PanelShape
import kotlinx.coroutines.delay
import kotlin.time.Clock
import kotlin.time.Instant

private val PROFILE_ORDER = listOf(Platform.PSN, Platform.STEAM, Platform.RETROACHIEVEMENTS, Platform.XBOX)

/** Plataforma vecina entre las vinculadas, en el orden PSN, Steam, RA, Xbox; sin dar la vuelta. Null si [current] no está vinculada. */
fun neighbourProfile(current: Platform, linked: List<Platform>, step: Int): Platform? {
    val ordered = PROFILE_ORDER.filter { it in linked }
    val i = ordered.indexOf(current)
    if (i < 0) return null
    return ordered.getOrNull(i + step)
}

/**
 * Espera antes del respaldo de foco: más que lo que tardan las pantallas en poner su foco inicial o en devolverlo
 * (el detalle lo intenta durante ~1 s).
 */
private const val FOCUS_FALLBACK_DELAY_MS = 1_500L
private const val FOCUS_FALLBACK_RETRY_MS = 250L

/**
 * Armazón de la app: fondo de puntos, barra superior (título, estado · hora, avatar), el contenido y la barra inferior
 * (pistas a los lados y el dock de secciones en el centro).
 *
 * [title] es el de la sección o pantalla; una pantalla lo sustituye con [ShellTitle]. [now] es la hora de la barra
 * superior: la app pasa la de su único reloj (`rememberNow`); por defecto, la del momento (pruebas). Con [legacyContent] el contenido
 * va en un panel oscuro heredado, para las pantallas aún sin rediseñar (temporal, hasta los planes 4b–4f).
 */
@Composable
fun AppShell(
    section: Section,
    enabled: Set<Section>,
    onSection: (Section) -> Unit,
    title: String,
    status: String?,
    avatarUrl: String?,
    hints: List<Hint>,
    legacyContent: Boolean = true,
    now: Instant = Clock.System.now(),
    content: @Composable () -> Unit,
) {
    val dockRequesters = remember { Section.entries.associateWith { FocusRequester() } }
    val titleState = remember { ShellTitleState() }
    val hasFocus = remember { mutableStateOf(false) }
    val focusManager = LocalFocusManager.current
    // Respaldo: si nada de la ventana tiene el foco (la pantalla nueva no lo puso, o desapareció el elemento enfocado y
    // la pantalla no lo devolvió), va al primer elemento del contenido y, si no tiene ninguno, al botón del dock de la
    // sección. Sin foco Compose no entrega teclas: Esc/F5 no harían nada y en Android B/Y/X irían a la traducción del
    // sistema (B cerraría la app). Solo actúa sin foco: nunca se lo quita a nadie.
    LaunchedEffect(hasFocus.value, section) {
        if (hasFocus.value) return@LaunchedEffect
        delay(FOCUS_FALLBACK_DELAY_MS)
        while (!hasFocus.value) {
            // La barra superior no tiene nada enfocable: lo siguiente en el orden es el contenido y luego el dock, que
            // al entrar así manda el foco al botón de la sección.
            val moved = runCatching { focusManager.moveFocus(FocusDirection.Next) }.getOrDefault(false)
            if (!moved) runCatching { dockRequesters.getValue(section).requestFocus() }
            delay(FOCUS_FALLBACK_RETRY_MS)
        }
    }
    CompositionLocalProvider(LocalWindowHasFocus provides hasFocus, LocalShellTitle provides titleState) {
        Box(Modifier.fillMaxSize().onFocusChanged { hasFocus.value = it.hasFocus }) {
            LogrosBackground()
            Column(Modifier.fillMaxSize()) {
                TopBar(title = titleState.current ?: title, status = status, avatarUrl = avatarUrl, now = now)
                Box(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 16.dp)) {
                    if (legacyContent) {
                        // Las pantallas viejas son oscuras: tema oscuro dentro del panel aunque el sistema esté en claro.
                        Box(Modifier.fillMaxSize().clip(PanelShape).background(LogrosColors.Background, PanelShape)) {
                            LogrosTheme(dark = true) { content() }
                        }
                    } else {
                        content()
                    }
                }
                BottomBar(section, enabled, onSection, hints, dockRequesters)
            }
        }
    }
}
