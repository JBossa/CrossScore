package dev.logros.ui.backlog

import dev.logros.core.model.GameKey
import dev.logros.core.model.Platform

internal class BacklogJsonException(message: String) : IllegalArgumentException(message)

/**
 * Codificador y decodificador JSON mínimo sin dependencias externas para persistir el backlog
 * con el mismo esquema que Windows (compatible con campos heredados como `PlayNext`) y leer
 * respuestas de la tienda de Steam.
 */
internal object BacklogJson {
    fun encodeEntries(entries: List<BacklogEntry>): String = buildString {
        append('[')
        entries.forEachIndexed { index, entry ->
            if (index > 0) append(',')
            encodeEntry(this, entry)
        }
        append(']')
    }

    fun decodeEntries(raw: String): List<BacklogEntry> {
        val root = JsonParser(raw).parseValue()
        val array = root as? List<*> ?: throw BacklogJsonException("Se esperaba un arreglo JSON.")
        return array.mapNotNull { item ->
            val obj = item as? Map<*, *> ?: throw BacklogJsonException("Entrada de backlog inválida.")
            decodeEntry(obj)
        }
    }

    fun parseObject(raw: String): Map<String, Any?> {
        val root = JsonParser(raw).parseValue()
        @Suppress("UNCHECKED_CAST")
        return root as? Map<String, Any?> ?: throw BacklogJsonException("Se esperaba un objeto JSON.")
    }

    private fun encodeEntry(out: StringBuilder, entry: BacklogEntry) {
        out.append('{')
        out.append("\"Game\":")
        encodeTitle(out, entry.game)
        out.append(",\"PlannedPlatform\":")
        encodeStringOrNull(out, entry.plannedPlatform)
        if (entry.trackedKey != null) {
            out.append(",\"TrackedPlatform\":")
            encodeString(out, entry.trackedKey.platform.name)
            out.append(",\"TrackedExternalId\":")
            encodeString(out, entry.trackedKey.externalId)
        }
        out.append('}')
    }

    private fun encodeTitle(out: StringBuilder, title: BacklogTitle) {
        out.append('{')
        out.append("\"Id\":").append(title.id)
        out.append(",\"Name\":")
        encodeString(out, title.name)
        out.append(",\"CoverUrl\":")
        encodeStringOrNull(out, title.coverUrl)
        out.append(",\"Year\":")
        encodeStringOrNull(out, title.year)
        out.append(",\"Platforms\":[")
        title.platforms.forEachIndexed { i, platform ->
            if (i > 0) out.append(',')
            encodeString(out, platform)
        }
        out.append(']')
        out.append(",\"SteamAppId\":")
        if (title.steamAppId == null) out.append("null") else out.append(title.steamAppId.toString())
        out.append(",\"IgdbSlug\":")
        encodeStringOrNull(out, title.igdbSlug)
        out.append('}')
    }

    private fun decodeEntry(obj: Map<*, *>): BacklogEntry {
        val gameObj = obj.field("Game", "game") as? Map<*, *>
            ?: throw BacklogJsonException("Falta el objeto Game.")
        val id = (gameObj.field("Id", "id") as? Number)?.toLong()
            ?: throw BacklogJsonException("Falta Id.")
        val name = gameObj.field("Name", "name") as? String
            ?: throw BacklogJsonException("Falta Name.")
        val coverUrl = gameObj.field("CoverUrl", "coverUrl") as? String
        val year = gameObj.field("Year", "year") as? String
        val platformsRaw = gameObj.field("Platforms", "platforms") as? List<*>
        val platforms = platformsRaw?.mapNotNull { it as? String }.orEmpty()
        val steamLong = (gameObj.field("SteamAppId", "steamAppId") as? Number)?.toLong()
        val steamAppId = steamLong?.takeIf { it in 0L..UInt.MAX_VALUE.toLong() }?.toUInt()
        val igdbSlug = gameObj.field("IgdbSlug", "igdbSlug") as? String
        val plannedPlatform = obj.field("PlannedPlatform", "plannedPlatform") as? String
        val trackedPlatformName = obj.field("TrackedPlatform", "trackedPlatform") as? String
        val trackedExternalId = obj.field("TrackedExternalId", "trackedExternalId") as? String
        val trackedPlatform = trackedPlatformName?.let { raw ->
            Platform.entries.firstOrNull { it.name == raw }
        }
        val trackedKey = if (trackedPlatform != null && !trackedExternalId.isNullOrEmpty()) {
            GameKey(trackedPlatform, trackedExternalId)
        } else {
            null
        }
        return BacklogEntry(
            game = BacklogTitle(
                id = id,
                name = name,
                coverUrl = coverUrl,
                year = year,
                platforms = platforms,
                steamAppId = steamAppId,
                igdbSlug = igdbSlug,
            ),
            plannedPlatform = plannedPlatform,
            trackedKey = trackedKey,
        )
    }

    private fun Map<*, *>.field(primary: String, fallback: String): Any? =
        if (containsKey(primary)) get(primary) else get(fallback)

    private fun encodeStringOrNull(out: StringBuilder, value: String?) {
        if (value == null) out.append("null") else encodeString(out, value)
    }

    private fun encodeString(out: StringBuilder, value: String) {
        out.append('"')
        for (ch in value) {
            when (ch) {
                '"' -> out.append("\\\"")
                '\\' -> out.append("\\\\")
                '\b' -> out.append("\\b")
                '\u000C' -> out.append("\\f")
                '\n' -> out.append("\\n")
                '\r' -> out.append("\\r")
                '\t' -> out.append("\\t")
                else -> if (ch.code < 0x20) {
                    out.append("\\u")
                    out.append(ch.code.toString(16).padStart(4, '0'))
                } else {
                    out.append(ch)
                }
            }
        }
        out.append('"')
    }
}

private class JsonParser(private val text: String) {
    private var pos = 0

    fun parseValue(): Any? {
        skipWhitespace()
        val value = readValue()
        skipWhitespace()
        if (pos != text.length) {
            throw BacklogJsonException("Contenido inesperado en posición $pos.")
        }
        return value
    }

    private fun readValue(): Any? {
        skipWhitespace()
        if (pos >= text.length) throw BacklogJsonException("Fin de JSON inesperado.")
        return when (val ch = text[pos]) {
            '{' -> readObject()
            '[' -> readArray()
            '"' -> readString()
            't' -> readLiteral("true", true)
            'f' -> readLiteral("false", false)
            'n' -> readLiteral("null", null)
            '-', in '0'..'9' -> readNumber()
            else -> throw BacklogJsonException("Carácter inesperado '$ch' en posición $pos.")
        }
    }

    private fun readObject(): Map<String, Any?> {
        expect('{')
        skipWhitespace()
        val result = LinkedHashMap<String, Any?>()
        if (peek('}')) {
            pos++
            return result
        }
        while (true) {
            skipWhitespace()
            if (pos >= text.length || text[pos] != '"') {
                throw BacklogJsonException("Se esperaba una clave en posición $pos.")
            }
            val key = readString()
            skipWhitespace()
            expect(':')
            val value = readValue()
            result[key] = value
            skipWhitespace()
            when {
                peek(',') -> pos++
                peek('}') -> {
                    pos++
                    return result
                }
                else -> throw BacklogJsonException("Se esperaba ',' o '}' en posición $pos.")
            }
        }
    }

    private fun readArray(): List<Any?> {
        expect('[')
        skipWhitespace()
        val result = ArrayList<Any?>()
        if (peek(']')) {
            pos++
            return result
        }
        while (true) {
            result.add(readValue())
            skipWhitespace()
            when {
                peek(',') -> pos++
                peek(']') -> {
                    pos++
                    return result
                }
                else -> throw BacklogJsonException("Se esperaba ',' o ']' en posición $pos.")
            }
        }
    }

    private fun readString(): String {
        expect('"')
        val out = StringBuilder()
        while (pos < text.length) {
            val ch = text[pos++]
            when (ch) {
                '"' -> return out.toString()
                '\\' -> {
                    if (pos >= text.length) throw BacklogJsonException("Escape incompleto.")
                    when (val esc = text[pos++]) {
                        '"' -> out.append('"')
                        '\\' -> out.append('\\')
                        '/' -> out.append('/')
                        'b' -> out.append('\b')
                        'f' -> out.append('\u000C')
                        'n' -> out.append('\n')
                        'r' -> out.append('\r')
                        't' -> out.append('\t')
                        'u' -> {
                            if (pos + 4 > text.length) throw BacklogJsonException("Escape unicode incompleto.")
                            val hex = text.substring(pos, pos + 4)
                            val code = hex.toIntOrNull(16)
                                ?: throw BacklogJsonException("Escape unicode inválido: $hex")
                            out.append(code.toChar())
                            pos += 4
                        }
                        else -> throw BacklogJsonException("Escape inválido '\\$esc'.")
                    }
                }
                else -> {
                    if (ch.code < 0x20) throw BacklogJsonException("Carácter de control en cadena.")
                    out.append(ch)
                }
            }
        }
        throw BacklogJsonException("Cadena sin cierre.")
    }

    private fun readNumber(): Number {
        val start = pos
        if (peek('-')) pos++
        if (pos >= text.length || text[pos] !in '0'..'9') {
            throw BacklogJsonException("Número inválido en posición $start.")
        }
        if (text[pos] == '0') {
            pos++
        } else {
            while (pos < text.length && text[pos] in '0'..'9') pos++
        }
        var isFloat = false
        if (peek('.')) {
            isFloat = true
            pos++
            if (pos >= text.length || text[pos] !in '0'..'9') {
                throw BacklogJsonException("Fracción inválida en posición $pos.")
            }
            while (pos < text.length && text[pos] in '0'..'9') pos++
        }
        if (peek('e') || peek('E')) {
            isFloat = true
            pos++
            if (peek('+') || peek('-')) pos++
            if (pos >= text.length || text[pos] !in '0'..'9') {
                throw BacklogJsonException("Exponente inválido en posición $pos.")
            }
            while (pos < text.length && text[pos] in '0'..'9') pos++
        }
        val raw = text.substring(start, pos)
        return if (isFloat) {
            raw.toDoubleOrNull() ?: throw BacklogJsonException("Número inválido: $raw")
        } else {
            raw.toLongOrNull() ?: raw.toDoubleOrNull() ?: throw BacklogJsonException("Número inválido: $raw")
        }
    }

    private fun <T> readLiteral(expected: String, value: T): T {
        if (!text.startsWith(expected, pos)) {
            throw BacklogJsonException("Literal inválido en posición $pos.")
        }
        pos += expected.length
        return value
    }

    private fun expect(ch: Char) {
        if (pos >= text.length || text[pos] != ch) {
            throw BacklogJsonException("Se esperaba '$ch' en posición $pos.")
        }
        pos++
    }

    private fun peek(ch: Char): Boolean = pos < text.length && text[pos] == ch

    private fun skipWhitespace() {
        while (pos < text.length && text[pos] in " \t\r\n") pos++
    }
}
