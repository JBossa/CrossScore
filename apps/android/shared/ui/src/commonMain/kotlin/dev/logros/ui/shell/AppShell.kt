package dev.logros.ui.shell

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import dev.logros.core.model.Account
import dev.logros.core.model.Platform
import dev.logros.ui.components.LocalWindowHasFocus
import dev.logros.ui.design.LogrosBackground
import dev.logros.ui.design.LogrosIcons
import dev.logros.ui.design.focusGlow
import dev.logros.ui.design.glass
import dev.logros.ui.input.Hint
import dev.logros.ui.nav.Section
import dev.logros.ui.theme.Logros
import dev.logros.ui.theme.PanelShape
import kotlinx.coroutines.delay

private val PROFILE_ORDER = listOf(Platform.PSN, Platform.STEAM, Platform.RETROACHIEVEMENTS, Platform.XBOX)

/** Plataforma vecina entre las vinculadas, en el orden PSN, Steam, RA, Xbox; sin dar la vuelta. Null si [current] no está vinculada. */
fun neighbourProfile(current: Platform, linked: List<Platform>, step: Int): Platform? {
    val ordered = PROFILE_ORDER.filter { it in linked }
    val i = ordered.indexOf(current)
    if (i < 0) return null
    return ordered.getOrNull(i + step)
}

/** Las filas de perfil de la barra lateral: una por cuenta vinculada, en el orden PSN, Steam, RA, Xbox. */
fun sidebarProfiles(accounts: List<Account>): List<SidebarProfile> =
    PROFILE_ORDER.mapNotNull { p -> accounts.firstOrNull { it.platform == p } }
        .map { SidebarProfile(it.platform, it.username, it.avatarUrl) }

/**
 * Espera antes del respaldo de foco: más que lo que tardan las pantallas en poner su foco inicial o en devolverlo
 * (el detalle lo intenta durante ~1 s).
 */
private const val FOCUS_FALLBACK_DELAY_MS = 1_500L
private const val FOCUS_FALLBACK_RETRY_MS = 250L
private const val CRASH_NOTICE_DURATION_MS = 8_000L

const val GLOBAL_SEARCH_TAG = "sidebar-search-games"
const val CRASH_NOTICE_TAG = "shell.crash.notice"
const val CRASH_NOTICE_TEXT =
    "La app se cerró inesperadamente la última vez. Los registros están en Ajustes → Registros."

/**
 * Armazón de la app: el fondo, la barra lateral a la izquierda (expandida desde [SIDEBAR_EXPANDED_MIN_WIDTH_DP] dp de
 * ancho; si no, riel de iconos) y, a su derecha, el contenido con la línea de pistas abajo a la derecha.
 *
 * La fila de un perfil se marca si [section] es Perfiles y [currentProfile] es su plataforma.
 */
@Composable
fun AppShell(
    section: Section,
    enabled: Set<Section>,
    onSection: (Section) -> Unit,
    profiles: List<SidebarProfile>,
    currentProfile: Platform?,
    onProfile: (Platform) -> Unit,
    onAddProfile: () -> Unit,
    sync: SidebarSync,
    onSync: () -> Unit,
    hints: List<Hint>,
    settingsAlert: Boolean = false,
    crashNotice: Boolean = false,
    onDismissCrashNotice: () -> Unit = {},
    onSearch: (() -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    val sidebarFocus = remember { SidebarFocus() }
    val hasFocus = remember { mutableStateOf(false) }
    val focusManager = LocalFocusManager.current
    val currentOnDismissCrashNotice by rememberUpdatedState(onDismissCrashNotice)
    LaunchedEffect(crashNotice) {
        if (!crashNotice) return@LaunchedEffect
        delay(CRASH_NOTICE_DURATION_MS)
        currentOnDismissCrashNotice()
    }
    // Sin seleccionado a la vista (Perfiles mientras cargan las cuentas), Inicio.
    val barFallback by rememberUpdatedState(
        sidebarFocus.selected(section, currentProfile, profiles) ?: sidebarFocus.of(Section.HOME),
    )
    // Respaldo: si nada de la ventana tiene el foco (la pantalla nueva no lo puso, o desapareció el elemento enfocado y
    // la pantalla no lo devolvió), va al primer elemento del contenido y, si no tiene ninguno, al elemento de la barra
    // de la sección. Sin foco Compose no entrega teclas: Esc/F5 no harían nada y en Android B/Y/X irían a la
    // traducción del sistema (B cerraría la app). Solo actúa sin foco: nunca se lo quita a nadie.
    LaunchedEffect(hasFocus.value, section) {
        if (hasFocus.value) return@LaunchedEffect
        delay(FOCUS_FALLBACK_DELAY_MS)
        while (!hasFocus.value) {
            // El contenido va antes que la barra en el orden de `Next`; la barra, al entrar así, manda el foco a su
            // elemento seleccionado.
            val moved = runCatching { focusManager.moveFocus(FocusDirection.Next) }.getOrDefault(false)
            if (!moved) runCatching { barFallback?.requestFocus() }
            delay(FOCUS_FALLBACK_RETRY_MS)
        }
    }
    CompositionLocalProvider(LocalWindowHasFocus provides hasFocus) {
        BoxWithConstraints(Modifier.fillMaxSize().onFocusChanged { hasFocus.value = it.hasFocus }) {
            val expanded = maxWidth >= SIDEBAR_EXPANDED_MIN_WIDTH_DP.dp
            LogrosBackground()
            Layout(
                content = {
                    Column(Modifier.fillMaxSize().padding(start = 12.dp, top = 10.dp, end = 12.dp, bottom = 6.dp)) {
                        Box(Modifier.weight(1f).fillMaxWidth()) {
                            // El contenido siempre en el mismo sitio del árbol: lo que haya dentro (el deslizamiento entre
                            // secciones) no se rehace al cambiar de pantalla.
                            Box(Modifier.fillMaxSize().restoresFocusOnReturn()) { content() }
                            if (onSearch != null) {
                                FloatingSearchButton(
                                    onClick = onSearch,
                                    modifier = Modifier
                                        .align(Alignment.BottomEnd)
                                        .padding(end = 12.dp, bottom = 10.dp),
                                )
                            }
                            if (crashNotice) {
                                CrashNoticeBanner(
                                    onDismiss = { currentOnDismissCrashNotice() },
                                    modifier = Modifier
                                        .align(Alignment.BottomCenter)
                                        .padding(horizontal = 16.dp, vertical = 12.dp),
                                )
                            }
                        }
                        if (hints.isNotEmpty()) {
                            HorizontalDivider(color = Logros.palette.border)
                            HintLine(hints, Modifier.align(Alignment.End).padding(top = 6.dp))
                        }
                    }
                    Sidebar(
                        expanded = expanded,
                        section = section,
                        enabled = enabled,
                        onSection = onSection,
                        profiles = profiles,
                        currentProfile = currentProfile,
                        onProfile = onProfile,
                        onAddProfile = onAddProfile,
                        sync = sync,
                        onSync = onSync,
                        focus = sidebarFocus,
                        settingsAlert = settingsAlert,
                    )
                },
                modifier = Modifier.fillMaxSize(),
            ) { measurables, constraints ->
                val (main, bar) = measurables
                val barPlaceable = bar.measure(constraints.copy(minWidth = 0))
                val mainWidth = (constraints.maxWidth - barPlaceable.width).coerceAtLeast(0)
                val mainPlaceable = main.measure(Constraints.fixed(mainWidth, constraints.maxHeight))
                layout(constraints.maxWidth, constraints.maxHeight) {
                    // El orden de colocación es el de `moveFocus(Next)`: el contenido se coloca primero para que el
                    // respaldo de foco empiece por él. La barra queda a la izquierda (y encima, con su halo).
                    mainPlaceable.place(barPlaceable.width, 0)
                    barPlaceable.place(0, 0)
                }
            }
        }
    }
}

/**
 * Al volver al grupo con el D-pad (o `moveFocus`), el foco vuelve al elemento que lo tenía al salir, si sigue ahí; si
 * no, el de siempre (el más cercano). Pedir el foco de un elemento concreto (el foco inicial de una pantalla nueva) no
 * se desvía: `focusRestorer()` también lo desviaría, y durante el deslizamiento al elemento de la pantalla que sale.
 */
@Composable
private fun Modifier.restoresFocusOnReturn(): Modifier {
    val group = remember { FocusRequester() }
    return focusRequester(group)
        .focusProperties {
            onExit = { group.saveFocusedChild() }
            onEnter = { if (requestedFocusDirection != FocusDirection.Enter) group.restoreFocusedChild() }
        }
        .focusGroup()
}

@Composable
private fun FloatingSearchButton(onClick: () -> Unit, modifier: Modifier = Modifier) {
    val p = Logros.palette
    val container = p.surface.copy(alpha = if (p.isDark) 0.86f else 0.92f)
    Box(
        modifier
            .testTag(GLOBAL_SEARCH_TAG)
            .shadow(elevation = 6.dp, shape = CircleShape, clip = false)
            .size(42.dp)
            .focusGlow(CircleShape, grow = false)
            .clip(CircleShape)
            .background(container, CircleShape)
            .border(1.dp, p.border, CircleShape)
            .clickable(
                interactionSource = null,
                indication = ripple(color = p.text),
                role = Role.Button,
                onClick = onClick,
            )
            .semantics { contentDescription = "Buscar juegos" },
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            LogrosIcons.Search,
            contentDescription = null,
            tint = p.text,
            modifier = Modifier.size(19.dp),
        )
    }
}

@Composable
private fun CrashNoticeBanner(onDismiss: () -> Unit, modifier: Modifier = Modifier) {
    val p = Logros.palette
    Row(
        modifier
            .testTag(CRASH_NOTICE_TAG)
            .glass(PanelShape)
            .border(1.dp, p.danger.copy(alpha = 0.65f), PanelShape)
            .clickable(role = Role.Button, onClick = onDismiss)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(LogrosIcons.Warning, contentDescription = null, tint = p.danger, modifier = Modifier.size(20.dp))
        Text(CRASH_NOTICE_TEXT, style = Logros.type.body, color = p.text)
    }
}
