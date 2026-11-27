package dev.logros.connectors.steamgriddb

private val MARKS = Regex("[™®©]")
private val TILDE_BLOCK = Regex("~[^~]*~")
private val BRACKET_BLOCK = Regex("""\[[^\]]*]""")
private val PLATFORM_SUFFIX = Regex("""(\s+-\s+PS[45]|\s*\((?:PS[45]|PC)\)|\s+PS[45])$""")
private val SPACES = Regex("""\s+""")
private val PUNCTUATION = Regex("""[^\p{L}\p{N}\s]""")

/**
 * Limpia un título para buscarlo en SteamGridDB; vacío significa «no buscable». La «/» pasa a ser un espacio: los
 * servidores suelen rechazar `%2F` dentro de un segmento de la ruta.
 */
fun cleanTitleForSearch(title: String): String {
    val base = title
        .replace(MARKS, "")
        .replace(TILDE_BLOCK, "")
        .replace(BRACKET_BLOCK, "")
        .replace("/", " ")
        .replace(SPACES, " ")
        .trim()
    return base.replace(PLATFORM_SUFFIX, "").replace(SPACES, " ").trim()
}

/**
 * Forma de comparar nombres de juegos: minúsculas, sin tildes ni otros diacríticos, «&» como «and», la «/» como un
 * espacio (igual que en [cleanTitleForSearch]), sin el resto de la puntuación y con los espacios recortados.
 */
internal fun normalizeForMatch(name: String): String =
    stripDiacritics(name.lowercase())
        .replace("&", " and ")
        .replace("/", " ")
        .replace(PUNCTUATION, "")
        .replace(SPACES, " ")
        .trim()

/** [s] sin diacríticos («Pokémon» → «Pokemon»). */
internal expect fun stripDiacritics(s: String): String
