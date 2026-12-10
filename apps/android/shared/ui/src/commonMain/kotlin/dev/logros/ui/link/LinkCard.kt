package dev.logros.ui.link

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.logros.core.model.Platform
import dev.logros.ui.design.PlatformTag
import dev.logros.ui.design.GlassPanel
import dev.logros.ui.theme.Logros

/** Formulario de vinculación desplazable en pantallas bajas. */
@Composable
internal fun LinkCard(
    platform: Platform,
    title: String,
    content: @Composable ColumnScope.() -> Unit,
) {
    Box(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(18.dp),
        contentAlignment = Alignment.Center,
    ) {
        GlassPanel(Modifier.widthIn(max = 500.dp).fillMaxWidth(), padding = 22.dp) {
            Column(
                Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    PlatformTag(platform, size = 28.dp)
                    Text(title, style = Logros.type.title, color = Logros.palette.text)
                }
                content()
            }
        }
    }
}
