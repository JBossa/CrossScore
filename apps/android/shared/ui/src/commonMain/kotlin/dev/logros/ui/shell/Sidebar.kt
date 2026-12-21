package dev.logros.ui.shell

import androidx.compose.foundation.Image
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import dev.logros.core.model.Platform
import dev.logros.ui.design.LogrosIcons
import dev.logros.ui.design.PlatformTag
import dev.logros.ui.design.bringIntoViewWithHalo
import dev.logros.ui.design.focusGlow
import dev.logros.ui.nav.Section
import dev.logros.ui.resources.Res
import dev.logros.ui.resources.crossscore_logo
import dev.logros.ui.theme.Logros
import dev.logros.ui.theme.lineOf
import org.jetbrains.compose.resources.painterResource

/** Una cuenta vinculada en la barra lateral. */
data class SidebarProfile(val platform: Platform, val username: String, val avatarUrl: String?)

enum class SyncDot { OK, SYNCING, ERROR, NEVER }

/** La fila de sincronización: el texto del estado y el color de su punto. */
data class SidebarSync(val text: String, val dot: SyncDot)

fun sidebarProfileTag(p: Platform): String = "sidebar-profile-${p.name}"
const val SIDEBAR_ADD_PROFILE_TAG = "sidebar-add-profile"
const val SIDEBAR_SYNC_TAG = "sidebar-sync"
const val SIDEBAR_SETTINGS_ALERT_TAG = "sidebar-settings-alert"

/** Desde este ancho (dp) la barra va expandida; por debajo (la Thor) es un riel de iconos. */
const val SIDEBAR_EXPANDED_MIN_WIDTH_DP = 1000

private val ExpandedWidth = 232.dp
private val RailWidth = 80.dp
private val ItemHeight = 44.dp
private val RailSectionHeight = 48.dp
private val CompactRailItemHeight = 36.dp

/** Lo que se difumina el borde de la zona desplazable cuando hay más contenido por ese lado. */
private val ScrollFade = 18.dp
private val ItemShape = RoundedCornerShape(12.dp)
private const val DISABLED_ALPHA = 0.38f
private const val ADD_PROFILE_TEXT = "Agregar perfil"

/** Secciones con elemento propio en la barra; a Perfiles se llega por sus filas o con L2/R2. */
private val SIDEBAR_SECTIONS = listOf(
    Section.HOME, Section.GAMES, Section.HALL_OF_FAME, Section.BACKLOG, Section.TIER_LISTS, Section.STATS, Section.SETTINGS,
)

/** Los `FocusRequester` de los elementos de la barra: para entrar por el seleccionado y para el respaldo de foco. */
@Stable
internal class SidebarFocus {
    private val sections = SIDEBAR_SECTIONS.associateWith { FocusRequester() }
    private val profiles = Platform.entries.associateWith { FocusRequester() }

    fun of(s: Section): FocusRequester? = sections[s]

    fun of(p: Platform): FocusRequester = profiles.getValue(p)

    /** El elemento seleccionado: la fila del perfil abierto en Perfiles o el de la sección; null si no se ve ninguno. */
    fun selected(section: Section, currentProfile: Platform?, shown: List<SidebarProfile>): FocusRequester? =
        if (section == Section.PROFILES) {
            currentProfile?.takeIf { p -> shown.any { it.platform == p } }?.let(::of)
        } else {
            of(section)
        }
}

/**
 * Barra lateral: logo, Inicio, Juegos, los perfiles (y «Agregar perfil») y, abajo, la sincronización y Ajustes.
 * Expandida muestra rótulos; en el riel (sin logo, para que respire) solo iconos y avatares, cada uno con su descripción. Con el D-pad se entra por
 * el elemento seleccionado y se recorre de arriba abajo; no se entra ni se sale por arriba o por abajo (solo de lado),
 * para que el foco no salte entre la barra y el contenido al llegar a un extremo.
 */
@Composable
internal fun Sidebar(
    expanded: Boolean,
    section: Section,
    enabled: Set<Section>,
    onSection: (Section) -> Unit,
    profiles: List<SidebarProfile>,
    currentProfile: Platform?,
    onProfile: (Platform) -> Unit,
    onAddProfile: () -> Unit,
    sync: SidebarSync,
    onSync: () -> Unit,
    focus: SidebarFocus,
    modifier: Modifier = Modifier,
    settingsAlert: Boolean = false,
) {
    val p = Logros.palette
    val selected = focus.selected(section, currentProfile, profiles)
    val line = p.border
    Column(
        modifier
            .fillMaxHeight()
            .width(if (expanded) ExpandedWidth else RailWidth)
            .background(p.surface)
            .drawBehind {
                val x = size.width - 0.5.dp.toPx()
                drawLine(line, Offset(x, 0f), Offset(x, size.height), strokeWidth = 1.dp.toPx())
            }
            .focusProperties {
                // Al entrar con el D-pad o con `moveFocus` (no con un `requestFocus` concreto), al seleccionado.
                onEnter = {
                    when (requestedFocusDirection) {
                        FocusDirection.Up, FocusDirection.Down -> cancelFocusChange()
                        FocusDirection.Enter -> Unit
                        else -> selected?.requestFocus()
                    }
                }
                onExit = {
                    if (requestedFocusDirection == FocusDirection.Up || requestedFocusDirection == FocusDirection.Down) {
                        cancelFocusChange()
                    }
                }
            }
            .focusGroup(),
    ) {
        if (expanded) Logo()
        // Lo de arriba se desplaza si no cabe (riel con muchas cuentas en una pantalla baja); la sincronización y
        // Ajustes se quedan siempre abajo. El borde por el que queda contenido se difumina.
        val scroll = rememberScrollState()
        Column(
            Modifier
                .weight(1f)
                .fadingEdges(scroll)
                .verticalScroll(scroll)
                .padding(top = if (expanded) 4.dp else 12.dp, bottom = if (expanded) 4.dp else 8.dp),
            verticalArrangement = Arrangement.spacedBy(if (expanded) 2.dp else 0.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(if (expanded) 2.dp else 6.dp)) {
                SectionItem(Section.HOME, LogrosIcons.Home, expanded, section, enabled, onSection, focus)
                SectionItem(Section.GAMES, LogrosIcons.Games, expanded, section, enabled, onSection, focus)
                SectionItem(Section.HALL_OF_FAME, LogrosIcons.Trophy, expanded, section, enabled, onSection, focus)
                SectionItem(Section.BACKLOG, LogrosIcons.Backlog, expanded, section, enabled, onSection, focus)
                SectionItem(Section.TIER_LISTS, LogrosIcons.Layers, expanded, section, enabled, onSection, focus)
                SectionItem(Section.STATS, LogrosIcons.Stats, expanded, section, enabled, onSection, focus)
            }
            ProfilesHeader(expanded)
            Column(verticalArrangement = Arrangement.spacedBy(if (expanded) 2.dp else 10.dp)) {
                profiles.forEach { profile ->
                    // Con clave: al vincular o desvincular otra cuenta, cada fila conserva lo suyo (el foco, entre otras).
                    key(profile.platform) {
                        val isSelected = section == Section.PROFILES && currentProfile == profile.platform
                        ProfileItem(profile, expanded, isSelected, onProfile, focus)
                    }
                }
                if (profiles.mapTo(HashSet()) { it.platform }.size < Platform.entries.size) {
                    AddProfileItem(expanded, onAddProfile)
                }
            }
        }
        Box(
            Modifier
                .padding(horizontal = if (expanded) 24.dp else 20.dp, vertical = 6.dp)
                .fillMaxWidth()
                .height(1.dp)
                .background(line),
        )
        SyncItem(sync, expanded, onSync)
        Spacer(Modifier.height(if (expanded) 4.dp else 6.dp))
        SectionItem(Section.SETTINGS, LogrosIcons.Settings, expanded, section, enabled, onSection, focus, alertDot = settingsAlert)
        Spacer(Modifier.height(8.dp))
    }
}

/**
 * Difumina el borde superior o inferior de la zona desplazable mientras quede contenido por ese lado: se nota que
 * hay más sin barra de desplazamiento. Va antes de `verticalScroll`, para que afecte a la vista y no al contenido.
 */
private fun Modifier.fadingEdges(scroll: ScrollState): Modifier = this
    .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
    .drawWithContent {
        drawContent()
        val fade = ScrollFade.toPx().coerceAtMost(size.height / 2)
        if (scroll.canScrollBackward) {
            drawRect(
                Brush.verticalGradient(listOf(Color.Transparent, Color.Black), startY = 0f, endY = fade),
                size = Size(size.width, fade),
                blendMode = BlendMode.DstIn,
            )
        }
        if (scroll.canScrollForward) {
            val top = size.height - fade
            drawRect(
                Brush.verticalGradient(listOf(Color.Black, Color.Transparent), startY = top, endY = size.height),
                topLeft = Offset(0f, top),
                size = Size(size.width, fade),
                blendMode = BlendMode.DstIn,
            )
        }
    }

@Composable
private fun Logo() {
    val p = Logros.palette
    Row(
        Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 6.dp, start = 24.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Image(
            painterResource(Res.drawable.crossscore_logo),
            contentDescription = null,
            modifier = Modifier.size(30.dp).clip(RoundedCornerShape(8.dp)),
        )
        Text("CrossScore", style = Logros.type.title, color = p.text)
    }
}

@Composable
private fun ProfilesHeader(expanded: Boolean) {
    val p = Logros.palette
    if (expanded) {
        Text(
            sectionLabel(Section.PROFILES),
            style = Logros.type.label,
            color = p.textMuted,
            modifier = Modifier.padding(start = 24.dp, top = 12.dp, bottom = 2.dp),
        )
    } else {
        Box(Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 12.dp), contentAlignment = Alignment.Center) {
            Box(Modifier.size(28.dp, 1.dp).background(p.border))
        }
    }
}

@Composable
private fun SectionItem(
    s: Section,
    icon: ImageVector,
    expanded: Boolean,
    section: Section,
    enabled: Set<Section>,
    onSection: (Section) -> Unit,
    focus: SidebarFocus,
    alertDot: Boolean = false,
) {
    val p = Logros.palette
    val isSelected = s == section
    val label = sectionLabel(s)
    SidebarItem(
        expanded = expanded,
        tag = sidebarTag(s),
        description = label,
        onClick = { onSection(s) },
        isSelected = isSelected,
        isEnabled = s in enabled,
        requester = focus.of(s),
        railLabel = label,
        leading = {
            val tint = if (isSelected) p.accentLine else p.textMuted
            Box(Modifier.size(22.dp)) {
                Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(22.dp))
                if (alertDot) {
                    Box(
                        Modifier
                            .testTag(SIDEBAR_SETTINGS_ALERT_TAG)
                            .align(Alignment.TopEnd)
                            .offset(x = 3.dp, y = (-2).dp)
                            .size(8.dp)
                            .background(p.danger, CircleShape),
                    )
                }
            }
        },
    ) {
        val style = Logros.type.body.let { if (isSelected) it.copy(fontWeight = FontWeight.SemiBold) else it }
        Text(label, style = style, color = p.text, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun ProfileItem(
    profile: SidebarProfile,
    expanded: Boolean,
    isSelected: Boolean,
    onProfile: (Platform) -> Unit,
    focus: SidebarFocus,
) {
    val p = Logros.palette
    val platformColor = p.lineOf(profile.platform)
    SidebarItem(
        expanded = expanded,
        tag = sidebarProfileTag(profile.platform),
        description = profile.username,
        onClick = { onProfile(profile.platform) },
        isSelected = isSelected,
        requester = focus.of(profile.platform),
        selectedColor = platformColor.copy(alpha = if (p.isDark) 0.26f else 0.16f),
        focusColor = platformColor,
        leading = { Avatar(profile) },
    ) {
        // Con peso: la insignia se mide antes y nunca se corta; el usuario se queda el resto (con «…»).
        Text(
            profile.username,
            style = Logros.type.body,
            color = p.text,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        PlatformTag(profile.platform, size = 20.dp)
    }
}

@Composable
private fun AddProfileItem(expanded: Boolean, onAddProfile: () -> Unit) {
    val p = Logros.palette
    SidebarItem(
        expanded = expanded,
        tag = SIDEBAR_ADD_PROFILE_TAG,
        description = ADD_PROFILE_TEXT,
        onClick = onAddProfile,
        leading = {
            Box(Modifier.size(28.dp).border(1.dp, p.textMuted, CircleShape), contentAlignment = Alignment.Center) {
                Icon(LogrosIcons.Add, contentDescription = null, tint = p.textMuted, modifier = Modifier.size(18.dp))
            }
        },
    ) {
        Text(
            ADD_PROFILE_TEXT,
            style = Logros.type.body,
            color = p.textMuted,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun SyncItem(sync: SidebarSync, expanded: Boolean, onSync: () -> Unit) {
    val p = Logros.palette
    val dot = when (sync.dot) {
        SyncDot.OK -> p.success
        SyncDot.SYNCING -> p.accentLine
        SyncDot.ERROR -> p.danger
        SyncDot.NEVER -> p.textMuted
    }
    SidebarItem(
        expanded = expanded,
        tag = SIDEBAR_SYNC_TAG,
        description = sync.text,
        onClick = onSync,
        leading = {
            // El punto va sobre el icono: así el estado cabe en una línea (y en el riel se ve igual).
            Box(Modifier.size(22.dp)) {
                Icon(LogrosIcons.Sync, contentDescription = null, tint = p.textMuted, modifier = Modifier.size(22.dp))
                Box(
                    Modifier.align(Alignment.TopEnd).offset(x = 3.dp, y = (-2).dp).size(8.dp).background(dot, CircleShape),
                )
            }
        },
    ) {
        Text(
            sync.text,
            style = Logros.type.label.copy(fontWeight = FontWeight.Normal),
            color = p.textMuted,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** Avatar circular de 28 dp con la inicial del usuario mientras carga la imagen. */
@Composable
private fun Avatar(profile: SidebarProfile) {
    val p = Logros.palette
    Box(
        Modifier.size(28.dp).clip(CircleShape).background(p.surfaceRaised),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            profile.username.trim().take(1).uppercase(),
            style = Logros.type.label,
            color = p.text,
            modifier = Modifier.clearAndSetSemantics { },
        )
        if (profile.avatarUrl != null) {
            AsyncImage(
                model = profile.avatarUrl,
                contentDescription = null,
                modifier = Modifier.matchParentSize(),
                contentScale = ContentScale.Crop,
            )
        }
    }
}

/**
 * Elemento de la barra: seleccionado con el fondo suave del acento y borde de 1 dp; con foco, el halo. Expandido,
 * [leading] y [label] en fila; en el riel solo [leading], y [description] como descripción. Desactivado: al 38 %,
 * marcado `disabled`, sigue siendo enfocable (nada queda inalcanzable) y el clic no hace nada. [isSelected] null: es
 * una acción, no se marca `selected`.
 */
@Composable
private fun SidebarItem(
    expanded: Boolean,
    tag: String,
    description: String,
    onClick: () -> Unit,
    isSelected: Boolean? = null,
    isEnabled: Boolean = true,
    requester: FocusRequester? = null,
    railLabel: String? = null,
    selectedColor: Color? = null,
    focusColor: Color? = null,
    leading: @Composable () -> Unit,
    label: @Composable RowScope.() -> Unit,
) {
    val p = Logros.palette
    val activeFill = selectedColor ?: p.accentSoft
    val focusModifier = Modifier
        .testTag(tag)
        .then(if (requester != null) Modifier.focusRequester(requester) else Modifier)
        .bringIntoViewWithHalo(top = ScrollFade, bottom = ScrollFade)
        .focusGlow(ItemShape, grow = false, color = focusColor)
    if (!expanded && railLabel != null && isSelected != null) {
        Column(
            Modifier
                .padding(horizontal = 6.dp)
                .fillMaxWidth()
                .height(RailSectionHeight)
                .then(focusModifier)
                .then(if (isEnabled) Modifier else Modifier.alpha(DISABLED_ALPHA))
                .clip(ItemShape)
                .clickable(interactionSource = null, indication = ripple(color = p.text)) { if (isEnabled) onClick() }
                .semantics(mergeDescendants = true) {
                    selected = isSelected
                    if (!isEnabled) disabled()
                    contentDescription = description
                },
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Box(
                Modifier
                    .size(width = 48.dp, height = 26.dp)
                    .background(if (isSelected) activeFill else Color.Transparent, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                leading()
            }
            Spacer(Modifier.height(2.dp))
            Text(
                railLabel,
                style = Logros.type.label.copy(
                    fontSize = 10.sp,
                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                ),
                color = if (isSelected) p.text else p.textMuted,
                maxLines = 1,
                softWrap = false,
            )
        }
        return
    }
    val itemShape = if (!expanded && isSelected != null) CircleShape else ItemShape
    val compactFocusModifier = Modifier
        .testTag(tag)
        .then(if (requester != null) Modifier.focusRequester(requester) else Modifier)
        .bringIntoViewWithHalo(top = ScrollFade, bottom = ScrollFade)
        .focusGlow(itemShape, grow = false, color = focusColor)
    val marked = if (isSelected == true) {
        Modifier.background(activeFill, itemShape)
    } else {
        Modifier
    }
    val boxSize = if (expanded) {
        Modifier.padding(horizontal = 12.dp).fillMaxWidth().height(ItemHeight)
    } else if (isSelected != null) {
        Modifier.padding(horizontal = 22.dp).size(CompactRailItemHeight)
    } else {
        Modifier.padding(horizontal = 14.dp).fillMaxWidth().height(CompactRailItemHeight)
    }
    Box(
        boxSize
            .then(compactFocusModifier)
            // Después del foco: el borde y el halo se ven enteros también en un elemento desactivado.
            .then(if (isEnabled) Modifier else Modifier.alpha(DISABLED_ALPHA))
            .then(marked)
            .clip(itemShape)
            // Pulsación y paso del ratón con el color del texto (el de Material por defecto oscurece la barra oscura).
            .clickable(interactionSource = null, indication = ripple(color = p.text)) { if (isEnabled) onClick() }
            .semantics(mergeDescendants = true) {
                if (isSelected != null) selected = isSelected
                if (!isEnabled) disabled()
                if (!expanded) contentDescription = description
            },
        contentAlignment = Alignment.Center,
    ) {
        if (expanded) {
            Row(
                Modifier.fillMaxSize().padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                leading()
                label()
            }
        } else {
            leading()
        }
    }
}
