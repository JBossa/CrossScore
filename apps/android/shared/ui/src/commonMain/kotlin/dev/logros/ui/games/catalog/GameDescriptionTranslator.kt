package dev.logros.ui.games.catalog

import dev.logros.data.settings.SettingsStore
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.parameter
import io.ktor.client.statement.bodyAsText
import io.ktor.http.isSuccess
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import okio.ByteString.Companion.encodeUtf8
import kotlin.time.Duration.Companion.seconds

class GameDescriptionTranslator(private val http: HttpClient, private val settings: SettingsStore) {
    private val requests = Mutex()

    suspend fun getSpanish(description: String): String {
        val original = description.trim()
        if (original.isEmpty()) return original
        val key = "android.description-es.${original.encodeUtf8().sha256().hex()}"
        return requests.withLock {
            settings.observe(key).first()?.takeIf(String::isNotBlank)?.let { return it }
            val translated = PARAGRAPH_BREAK.split(original).map { paragraph ->
                translationSegments(paragraph).map { segment ->
                    withTimeoutOrNull(10.seconds) { translate(segment) }
                        ?: error("Se agotó el tiempo de espera de la traducción.")
                }.joinToString(" ")
            }.joinToString("\n\n")
            settings.put(key, translated)
            translated
        }
    }

    private suspend fun translate(segment: String): String {
        val response = http.get("https://api.mymemory.translated.net/get") {
            parameter("langpair", "en|es")
            parameter("q", segment)
        }
        check(response.status.isSuccess()) { "MyMemory no devolvió una traducción." }
        val payload = Json.parseToJsonElement(response.bodyAsText()) as? JsonObject
        val result = (payload?.get("responseData") as? JsonObject)?.get("translatedText").string()
        check(payload?.get("responseStatus").integer() == 200L && result != null) {
            "MyMemory no devolvió una traducción."
        }
        return decodeTranslationEntities(result)
    }
}

private val PARAGRAPH_BREAK = Regex("\\r?\\n\\s*\\r?\\n")

internal fun translationSegments(paragraph: String): List<String> = buildList {
    var remaining = paragraph.trim()
    while (remaining.encodeToByteArray().size > 500) {
        var boundary = 0
        var byteCount = 0
        var word = 0
        var sentence = 0
        while (boundary < remaining.length) {
            val char = remaining[boundary]
            if (char.isWhitespace()) {
                word = boundary
                if (boundary > 0 && remaining[boundary - 1] in ".!?") sentence = boundary
            }
            val length = if (char.isHighSurrogate() && remaining.getOrNull(boundary + 1)?.isLowSurrogate() == true) 2 else 1
            byteCount += when {
                length == 2 -> 4
                char.code < 0x80 -> 1
                char.code < 0x800 -> 2
                else -> 3
            }
            if (byteCount > 500) break
            boundary += length
        }
        val split = when {
            sentence > 0 -> sentence
            word > 0 -> word
            else -> boundary
        }
        add(remaining.substring(0, split).trimEnd())
        remaining = remaining.substring(split).trimStart()
    }
    if (remaining.isNotEmpty()) add(remaining)
}

private val HTML_ENTITY = Regex("&(#x[0-9a-fA-F]+|#[0-9]+|[a-zA-Z]+);")
private val NAMED_ENTITIES = mapOf(
    "amp" to "&", "quot" to "\"", "apos" to "'", "lt" to "<", "gt" to ">", "nbsp" to " ",
    "aacute" to "á", "eacute" to "é", "iacute" to "í", "oacute" to "ó", "uacute" to "ú",
    "Aacute" to "Á", "Eacute" to "É", "Iacute" to "Í", "Oacute" to "Ó", "Uacute" to "Ú",
    "ntilde" to "ñ", "Ntilde" to "Ñ", "uuml" to "ü", "Uuml" to "Ü", "iexcl" to "¡", "iquest" to "¿",
)

private fun decodeTranslationEntities(text: String): String = HTML_ENTITY.replace(text) { match ->
    val entity = match.groupValues[1]
    val codePoint = when {
        entity.startsWith("#x") -> entity.drop(2).toIntOrNull(16)
        entity.startsWith('#') -> entity.drop(1).toIntOrNull()
        else -> null
    } ?: return@replace NAMED_ENTITIES[entity] ?: match.value
    when (codePoint) {
        in 1..0xD7FF, in 0xE000..0xFFFF -> codePoint.toChar().toString()
        in 0x10000..0x10FFFF -> {
            val pair = codePoint - 0x10000
            "${(0xD800 + (pair shr 10)).toChar()}${(0xDC00 + (pair and 0x3FF)).toChar()}"
        }
        else -> match.value
    }
}.trim()
