package dev.logros.ui.games.catalog

import java.text.Normalizer

internal actual fun foldGameTitle(value: String): String =
    Normalizer.normalize(value, Normalizer.Form.NFD)
        .filterNot { it.category == CharCategory.NON_SPACING_MARK }.lowercase()
