package dev.logros.ui.tierlists

import androidx.compose.runtime.Composable

/** El destino de escritorio solo se usa en pruebas de Compose. */
@Composable
internal actual fun rememberTierListFiles(vm: TierListActions) = TierListFiles(open = {}, save = { _, _ -> })
