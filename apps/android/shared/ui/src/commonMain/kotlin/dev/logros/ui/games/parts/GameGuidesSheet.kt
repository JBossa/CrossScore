package dev.logros.ui.games.parts

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import dev.logros.core.model.Platform
import dev.logros.ui.design.BottomSheet
import dev.logros.ui.design.LogrosIcons
import dev.logros.ui.design.PlatformTag
import dev.logros.ui.design.PowerPyxLogo
import dev.logros.ui.design.focusGlow
import dev.logros.ui.games.catalog.GameGuideRules
import dev.logros.ui.games.catalog.GameGuides
import dev.logros.ui.games.catalog.catalogAttempt
import dev.logros.ui.theme.Logros
import dev.logros.ui.theme.TileShape
import kotlinx.coroutines.launch

const val DETAIL_GUIDES_BUTTON_TAG = "detail-guides-btn"
const val GUIDES_SHEET_TAG = "guides-sheet"
const val PSNP_LINK_SHEET_TAG = "psnp-link-sheet"

@Composable
internal fun GameGuidesLinks(
    guides: GameGuides,
    loading: Boolean,
    onOpenUrl: (String) -> Unit,
) {
    val p = Logros.palette
    if (loading && !guides.hasAny) {
        Text("Buscando guías disponibles…", style = Logros.type.body, color = p.textMuted)
        return
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        guides.psnProfiles?.let { psn ->
            GuideLinkRow(
                leading = { PlatformTag(Platform.PSN, size = 22.dp) },
                title = "PSNProfiles",
                subtitle = psn.subtitle,
                onClick = { onOpenUrl(psn.url) },
            )
        }
        guides.steam?.let { steam ->
            GuideLinkRow(
                leading = { PlatformTag(Platform.STEAM, size = 22.dp) },
                title = "Guías de Steam",
                subtitle = steam.subtitle,
                onClick = { onOpenUrl(steam.url) },
            )
        }
        guides.powerPyx?.let { powerPyx ->
            GuideLinkRow(
                leading = { PowerPyxLogo(Modifier.size(22.dp)) },
                title = "PowerPyx",
                subtitle = powerPyx.subtitle,
                onClick = { onOpenUrl(powerPyx.url) },
            )
        }
    }
}

@Composable
internal fun GameGuidesSheet(
    guides: GameGuides,
    loading: Boolean,
    hasCustomPsnUrl: Boolean,
    canEditPsnUrl: Boolean,
    onOpenUrl: (String) -> Unit,
    onEditPsnUrl: () -> Unit,
    onDismiss: () -> Unit,
) {
    BottomSheet(
        visible = true,
        onDismiss = onDismiss,
        title = "Guías",
        modifier = Modifier.testTag(GUIDES_SHEET_TAG),
    ) {
        GameGuidesLinks(guides = guides, loading = loading, onOpenUrl = onOpenUrl)
        if (!loading && !guides.hasAny) {
            Text(
                "No se encontraron guías automáticas en PSNProfiles, Steam ni PowerPyx para este juego.",
                style = Logros.type.body,
                color = Logros.palette.textMuted,
            )
        }
        if (canEditPsnUrl) {
            TextButton(onClick = onEditPsnUrl) {
                Text(if (hasCustomPsnUrl) "Editar enlace de PSNProfiles" else "Enlazar URL directa de PSNProfiles")
            }
        }
    }
}

@Composable
internal fun PsnProfilesLinkSheet(
    currentUrl: String?,
    save: suspend (String?) -> Unit,
    onDismiss: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val existing = remember(currentUrl) { GameGuideRules.tryNormalizePsnProfilesUrl(currentUrl) }
    var input by remember(existing) { mutableStateOf(existing.orEmpty()) }
    var saving by remember { mutableStateOf(false) }
    var saveError by remember { mutableStateOf(false) }
    val normalized = GameGuideRules.tryNormalizePsnProfilesUrl(input)
    val valid = normalized != null

    fun apply(value: String?) {
        saving = true
        saveError = false
        scope.launch {
            catalogAttempt { save(value) }.onSuccess { onDismiss() }.onFailure {
                saving = false
                saveError = true
            }
        }
    }

    BottomSheet(
        visible = true,
        onDismiss = onDismiss,
        title = "Guía de PSNProfiles",
        modifier = Modifier.testTag(PSNP_LINK_SHEET_TAG),
    ) {
        Text(
            "Pega la URL de la guía en psnprofiles.com para abrirla directamente desde esta ficha.",
            style = Logros.type.body,
            color = Logros.palette.textMuted,
        )
        OutlinedTextField(
            value = input,
            onValueChange = { input = it },
            modifier = Modifier.fillMaxWidth(),
            enabled = !saving,
            label = { Text("Enlace directo de PSNProfiles") },
            placeholder = { Text("https://psnprofiles.com/guides/…") },
            singleLine = true,
            isError = input.isNotBlank() && !valid,
            supportingText = if (input.isNotBlank() && !valid) {
                { Text("Usa una dirección válida de psnprofiles.com.") }
            } else {
                null
            },
        )
        if (saveError) {
            Text("No se pudo guardar el enlace de PSNProfiles.", style = Logros.type.body, color = Logros.palette.textMuted)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            TextButton(enabled = valid && !saving, onClick = { apply(normalized) }) {
                Text("Guardar enlace")
            }
            if (existing != null) {
                TextButton(enabled = !saving, onClick = { apply(null) }) {
                    Text("Volver a búsqueda automática")
                }
            }
        }
    }
}

@Composable
private fun GuideLinkRow(
    leading: @Composable () -> Unit,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
) {
    val p = Logros.palette
    Row(
        Modifier
            .fillMaxWidth()
            .focusGlow(TileShape, grow = false)
            .clip(TileShape)
            .background(p.surface, TileShape)
            .border(1.dp, p.border, TileShape)
            .clickable(interactionSource = null, indication = null, role = Role.Button, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        leading()
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = Logros.type.body, color = p.text)
            Text(subtitle, style = Logros.type.label, color = p.textMuted)
        }
        Icon(
            LogrosIcons.OpenInNew,
            contentDescription = null,
            tint = p.accentLine,
            modifier = Modifier.size(16.dp),
        )
    }
}
