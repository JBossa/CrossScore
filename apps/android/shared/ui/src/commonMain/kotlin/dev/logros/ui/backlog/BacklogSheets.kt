package dev.logros.ui.backlog

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChevronLeft
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import dev.logros.core.model.GameKey
import dev.logros.core.model.Platform
import dev.logros.ui.components.PadButton
import dev.logros.ui.components.PadButtonStyle
import dev.logros.ui.design.BottomSheet
import dev.logros.ui.design.LogrosIcons
import dev.logros.ui.design.Pill
import dev.logros.ui.design.PillEmphasis
import dev.logros.ui.design.PlatformTag
import dev.logros.ui.design.focusGlow
import dev.logros.ui.games.catalog.GameGuides
import dev.logros.ui.games.parts.GameGuidesLinks
import dev.logros.ui.theme.Logros
import dev.logros.ui.theme.PillShape
import dev.logros.ui.theme.TileShape

const val BACKLOG_EDITOR_SHEET_TAG = "backlog-editor-sheet"
const val BACKLOG_INFO_SHEET_TAG = "backlog-info-sheet"
const val BACKLOG_EDITOR_SAVE_TAG = "backlog-editor-save"
const val BACKLOG_EDITOR_REMOVE_TAG = "backlog-editor-remove"
const val BACKLOG_EDITOR_INFO_TAG = "backlog-editor-info"
const val BACKLOG_EDITOR_OPEN_TRACKED_TAG = "backlog-editor-open-tracked"
const val BACKLOG_EDITOR_ACHIEVEMENTS_TAG = "backlog-editor-achievements"
const val BACKLOG_INFO_PRIMARY_TAG = "backlog-info-primary"
const val BACKLOG_INFO_PREV_IMAGE_TAG = "backlog-info-prev-image"
const val BACKLOG_INFO_NEXT_IMAGE_TAG = "backlog-info-next-image"
const val BACKLOG_INFO_IMAGE_COUNTER_TAG = "backlog-info-image-counter"
const val BACKLOG_GUIDES_SECTION_TAG = "backlog-guides-section"
const val BACKLOG_GUIDES_EDIT_PSNP_TAG = "backlog-guides-edit-psnp"

fun backlogPlatformOptionTag(platform: Platform?): String =
    "backlog-platform-option-${platform?.name ?: "UNDECIDED"}"

/** Hoja «Planear partida» (puerto de `BacklogEditorDialog`). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun BacklogEditorSheet(
    state: BacklogEditorState,
    onSelectPlatform: (Platform?) -> Unit,
    onSave: () -> Unit,
    onRemove: () -> Unit,
    onOpenInfo: () -> Unit,
    onOpenTracked: (GameKey) -> Unit,
    onEditPsnGuide: () -> Unit = {},
    onDismiss: () -> Unit,
) {
    val p = Logros.palette
    val uriHandler = LocalUriHandler.current
    BottomSheet(
        visible = true,
        onDismiss = onDismiss,
        title = "Planear partida",
        modifier = Modifier.testTag(BACKLOG_EDITOR_SHEET_TAG),
    ) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BacklogCoverThumbnail(url = state.title.coverUrl, width = 68.dp, height = 92.dp)
            Column(
                Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    state.title.name,
                    style = Logros.type.title,
                    color = p.text,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                state.title.year?.let { year ->
                    Text(year, style = Logros.type.body, color = p.textMuted)
                }
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Pill(
                        text = "Info del juego",
                        modifier = Modifier
                            .testTag(BACKLOG_EDITOR_INFO_TAG)
                            .focusGlow(PillShape, grow = false)
                            .clickable(interactionSource = null, indication = null, role = Role.Button, onClick = onOpenInfo),
                        emphasis = PillEmphasis.GLASS,
                        leading = {
                            Icon(
                                Icons.Outlined.Info,
                                contentDescription = null,
                                tint = p.accentLine,
                                modifier = Modifier.size(15.dp),
                            )
                        },
                    )
                    state.trackedGameKey?.let { key ->
                        Pill(
                            text = "Abrir en biblioteca",
                            modifier = Modifier
                                .testTag(BACKLOG_EDITOR_OPEN_TRACKED_TAG)
                                .focusGlow(PillShape, grow = false)
                                .clickable(interactionSource = null, indication = null, role = Role.Button) {
                                    onDismiss()
                                    onOpenTracked(key)
                                },
                            emphasis = PillEmphasis.GLASS,
                            leading = {
                                Icon(
                                    LogrosIcons.Games,
                                    contentDescription = null,
                                    tint = p.accentLine,
                                    modifier = Modifier.size(15.dp),
                                )
                            },
                        )
                    }
                }
            }
        }

        SectionCard {
            Text("Logros", style = Logros.type.label, color = p.text)
            Text(
                state.achievementsStatus,
                style = Logros.type.body,
                color = p.textMuted,
                modifier = Modifier.testTag(BACKLOG_EDITOR_ACHIEVEMENTS_TAG),
            )
            state.title.steamPage?.let { steamUrl ->
                ExternalLinkPill("Ver en la tienda de Steam") {
                    runCatching { uriHandler.openUri(steamUrl) }
                }
            }
        }

        BacklogGuidesSection(
            guides = state.guides,
            loading = state.guidesLoading,
            hasCustomPsnUrl = state.customPsnProfilesUrl != null,
            canManageGuides = state.canManageGuides,
            onOpenUrl = { url -> runCatching { uriHandler.openUri(url) } },
            onEditPsnUrl = onEditPsnGuide,
        )

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("¿Dónde quieres jugar?", style = Logros.type.label, color = p.text)
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                PlatformOptionPill(
                    platform = null,
                    label = "Por decidir",
                    selected = state.selectedPlatform == null,
                    onClick = { onSelectPlatform(null) },
                )
                BacklogPlatforms.all.forEach { platform ->
                    PlatformOptionPill(
                        platform = platform,
                        label = BacklogPlatforms.label(platform),
                        selected = state.selectedPlatform == platform,
                        onClick = { onSelectPlatform(platform) },
                    )
                }
            }
            state.error?.let { errorText ->
                Text(errorText, style = Logros.type.body, color = p.danger)
            }
        }

        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            PadButton(
                text = if (state.isExisting) "Guardar cambios" else "Guardar en mi lista",
                onClick = onSave,
                active = !state.saving,
                modifier = Modifier.testTag(BACKLOG_EDITOR_SAVE_TAG),
            )
            if (state.isExisting) {
                PadButton(
                    text = "Quitar de la lista",
                    onClick = onRemove,
                    active = !state.saving,
                    style = PadButtonStyle.OUTLINED,
                    modifier = Modifier.testTag(BACKLOG_EDITOR_REMOVE_TAG),
                )
            }
        }
    }
}

/** Hoja «Información del juego» (puerto de `BacklogGameInfoDialog`). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun BacklogInfoSheet(
    state: BacklogInfoState,
    onStepImage: (Int) -> Unit,
    onSelectImage: (Int) -> Unit,
    onOpenEditor: () -> Unit,
    onOpenTracked: (GameKey) -> Unit,
    onEditPsnGuide: () -> Unit = {},
    onDismiss: () -> Unit,
) {
    val p = Logros.palette
    val uriHandler = LocalUriHandler.current
    BottomSheet(
        visible = true,
        onDismiss = onDismiss,
        title = "Información del juego",
        modifier = Modifier
            .testTag(BACKLOG_INFO_SHEET_TAG)
            .onPreviewKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown || state.images.size <= 1) return@onPreviewKeyEvent false
                when (event.key) {
                    Key.DirectionLeft -> {
                        onStepImage(-1)
                        true
                    }
                    Key.DirectionRight -> {
                        onStepImage(1)
                        true
                    }
                    else -> false
                }
            },
    ) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BacklogCoverThumbnail(url = state.displayCoverUrl, width = 72.dp, height = 98.dp)
            Column(
                Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    state.details?.name ?: state.title.name,
                    style = Logros.type.title,
                    color = p.text,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                state.releaseLine?.let { Text(it, style = Logros.type.body, color = p.textMuted) }
                state.details?.let { details ->
                    formatBacklogField("Géneros", details.genres)?.let {
                        Text(it, style = Logros.type.body, color = p.textMuted)
                    }
                    formatBacklogField("Desarrollo", details.developers)?.let {
                        Text(it, style = Logros.type.body, color = p.textMuted)
                    }
                    formatBacklogField("Publicación", details.publishers)?.let {
                        Text(it, style = Logros.type.body, color = p.textMuted)
                    }
                }
            }
        }

        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            PadButton(
                text = if (state.inBacklog) "Editar en mi lista" else "Añadir a mi lista",
                onClick = onOpenEditor,
                modifier = Modifier.testTag(BACKLOG_INFO_PRIMARY_TAG),
            )
            state.trackedGameKey?.let { key ->
                PadButton(
                    text = "Abrir en biblioteca",
                    onClick = {
                        onDismiss()
                        onOpenTracked(key)
                    },
                    style = PadButtonStyle.OUTLINED,
                )
            }
        }

        SectionCard {
            Text("Disponible en", style = Logros.type.label, color = p.text)
            Text(state.displayPlatformsText, style = Logros.type.body, color = p.textMuted)
        }

        if (state.loading) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    strokeWidth = 2.dp,
                    color = p.accentLine,
                )
                Text(INFO_LOADING_TEXT, style = Logros.type.body, color = p.textMuted)
            }
        }

        state.notice?.let { notice ->
            Text(notice, style = Logros.type.body, color = p.textMuted)
        }

        if (state.images.isNotEmpty()) {
            SectionCard {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Imágenes", style = Logros.type.label, color = p.text)
                    if (state.images.size > 1) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            SmallIconAction(
                                description = "Imagen anterior",
                                testTag = BACKLOG_INFO_PREV_IMAGE_TAG,
                                onClick = { onStepImage(-1) },
                            ) {
                                Icon(Icons.Outlined.ChevronLeft, contentDescription = null, tint = p.text, modifier = Modifier.size(18.dp))
                            }
                            Text(
                                "${state.selectedImageIndex + 1} de ${state.images.size}",
                                style = Logros.type.label,
                                color = p.textMuted,
                                modifier = Modifier.testTag(BACKLOG_INFO_IMAGE_COUNTER_TAG),
                            )
                            SmallIconAction(
                                description = "Imagen siguiente",
                                testTag = BACKLOG_INFO_NEXT_IMAGE_TAG,
                                onClick = { onStepImage(1) },
                            ) {
                                Icon(Icons.Outlined.ChevronRight, contentDescription = null, tint = p.text, modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }

                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(210.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(p.track),
                    contentAlignment = Alignment.Center,
                ) {
                    AsyncImage(
                        model = state.currentImageUrl,
                        contentDescription = null,
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Fit,
                    )
                }

                if (state.images.size > 1) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        state.images.forEachIndexed { index, url ->
                            val selected = index == state.selectedImageIndex
                            Box(
                                Modifier
                                    .width(104.dp)
                                    .height(58.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(p.track)
                                    .border(
                                        width = if (selected) 2.dp else 1.dp,
                                        color = if (selected) p.accentLine else p.border,
                                        shape = RoundedCornerShape(8.dp),
                                    )
                                    .focusGlow(RoundedCornerShape(8.dp), grow = false)
                                    .clickable(interactionSource = null, indication = null, role = Role.Button) {
                                        onSelectImage(index)
                                    }
                                    .semantics { contentDescription = "Ver imagen ${index + 1}" },
                            ) {
                                AsyncImage(
                                    model = url,
                                    contentDescription = null,
                                    modifier = Modifier.fillMaxSize(),
                                    contentScale = ContentScale.Crop,
                                )
                            }
                        }
                    }
                }
            }
        }

        state.displaySummary?.let { summary ->
            SectionCard {
                Text("Descripción", style = Logros.type.label, color = p.text)
                Text(summary, style = Logros.type.body, color = p.text)
            }
        }

        BacklogGuidesSection(
            guides = state.guides,
            loading = state.guidesLoading,
            hasCustomPsnUrl = state.customPsnProfilesUrl != null,
            canManageGuides = state.canManageGuides,
            onOpenUrl = { url -> runCatching { uriHandler.openUri(url) } },
            onEditPsnUrl = onEditPsnGuide,
        )

        if (state.displayIgdbPage != null || state.displaySteamPage != null) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                state.displayIgdbPage?.let { url ->
                    ExternalLinkPill("Ver ficha en IGDB") { runCatching { uriHandler.openUri(url) } }
                }
                state.displaySteamPage?.let { url ->
                    ExternalLinkPill("Ver en la tienda de Steam") { runCatching { uriHandler.openUri(url) } }
                }
            }
        }
    }
}

@Composable
private fun PlatformOptionPill(
    platform: Platform?,
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Pill(
        text = label,
        modifier = Modifier
            .testTag(backlogPlatformOptionTag(platform))
            .focusGlow(PillShape, grow = false)
            .selectable(
                selected = selected,
                interactionSource = null,
                indication = null,
                role = Role.RadioButton,
                onClick = onClick,
            ),
        emphasis = if (selected) PillEmphasis.ACCENT else PillEmphasis.GLASS,
        leading = platform?.let { p -> { PlatformTag(p, size = 18.dp) } },
    )
}

@Composable
private fun ExternalLinkPill(text: String, onClick: () -> Unit) {
    val p = Logros.palette
    Pill(
        text = text,
        modifier = Modifier
            .focusGlow(PillShape, grow = false)
            .clickable(interactionSource = null, indication = null, role = Role.Button, onClick = onClick),
        emphasis = PillEmphasis.GLASS,
        leading = {
            Icon(
                LogrosIcons.OpenInNew,
                contentDescription = null,
                tint = p.accentLine,
                modifier = Modifier.size(14.dp),
            )
        },
    )
}

@Composable
private fun BacklogGuidesSection(
    guides: GameGuides,
    loading: Boolean,
    hasCustomPsnUrl: Boolean,
    canManageGuides: Boolean,
    onOpenUrl: (String) -> Unit,
    onEditPsnUrl: () -> Unit,
) {
    if (!canManageGuides && !guides.hasAny && !loading) return
    val p = Logros.palette
    SectionCard(modifier = Modifier.testTag(BACKLOG_GUIDES_SECTION_TAG)) {
        Text("Guías", style = Logros.type.label, color = p.text)
        if (guides.hasAny || loading) {
            GameGuidesLinks(guides = guides, loading = loading, onOpenUrl = onOpenUrl)
        }
        if (!loading && !guides.hasAny) {
            Text(
                "No se encontraron guías automáticas en PSNProfiles, Steam ni PowerPyx para este juego.",
                style = Logros.type.body,
                color = p.textMuted,
            )
        }
        if (canManageGuides) {
            TextButton(
                onClick = onEditPsnUrl,
                modifier = Modifier.testTag(BACKLOG_GUIDES_EDIT_PSNP_TAG),
            ) {
                Text(if (hasCustomPsnUrl) "Editar enlace de PSNProfiles" else "Enlazar URL directa de PSNProfiles")
            }
        }
    }
}

@Composable
private fun SectionCard(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val p = Logros.palette
    Column(
        modifier
            .fillMaxWidth()
            .background(p.surface, TileShape)
            .border(1.dp, p.border, TileShape)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        content()
    }
}

@Composable
internal fun SmallIconAction(
    description: String,
    testTag: String,
    onClick: () -> Unit,
    content: @Composable () -> Unit,
) {
    val p = Logros.palette
    val shape = RoundedCornerShape(10.dp)
    Box(
        Modifier
            .size(34.dp)
            .testTag(testTag)
            .focusGlow(shape, grow = false)
            .background(p.surface, shape)
            .border(1.dp, p.border, shape)
            .clickable(interactionSource = null, indication = null, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        content()
    }
}

@Composable
internal fun BacklogCoverThumbnail(
    url: String?,
    width: Dp,
    height: Dp,
    modifier: Modifier = Modifier,
) {
    val p = Logros.palette
    val shape = RoundedCornerShape(8.dp)
    var failed by remember(url) { mutableStateOf(false) }
    Box(
        modifier
            .width(width)
            .height(height)
            .clip(shape)
            .background(p.track)
            .border(1.dp, p.border, shape),
        contentAlignment = Alignment.Center,
    ) {
        if (!url.isNullOrBlank() && !failed) {
            AsyncImage(
                model = url,
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
                onError = { failed = true },
            )
        } else {
            Icon(
                LogrosIcons.Games,
                contentDescription = null,
                tint = p.accentLine.copy(alpha = 0.7f),
                modifier = Modifier.size(20.dp),
            )
        }
    }
}
