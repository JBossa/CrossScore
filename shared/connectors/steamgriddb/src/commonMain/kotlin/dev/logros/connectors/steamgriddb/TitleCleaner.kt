package dev.logros.connectors.steamgriddb

private val MARKS = Regex("[™®©]")
private val TILDE_BLOCK = Regex("~[^~]*~")
private val BRACKET_BLOCK = Regex("""\[[^\]]*]""")
private val PLATFORM_SUFFIX = Regex("""(\s+-\s+PS[45]|\s*\(PS[45]\)|\s+PS[45])$""")
private val SPACES = Regex("""\s+""")

/** Limpia un título para buscarlo en SteamGridDB; vacío significa «no buscable». */
fun cleanTitleForSearch(title: String): String {
    val base = title
        .replace(MARKS, "")
        .replace(TILDE_BLOCK, "")
        .replace(BRACKET_BLOCK, "")
        .replace(SPACES, " ")
        .trim()
    return base.replace(PLATFORM_SUFFIX, "").replace(SPACES, " ").trim()
}
