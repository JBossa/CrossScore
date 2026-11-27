package dev.logros.connectors.steamgriddb

import java.text.Normalizer

private val MARKS = Regex("""\p{Mn}+""")

internal actual fun stripDiacritics(s: String): String =
    Normalizer.normalize(s, Normalizer.Form.NFD).replace(MARKS, "")
