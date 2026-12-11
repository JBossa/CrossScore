package dev.logros.ui.games.parts

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.logros.core.model.Platform
import dev.logros.ui.design.Pill
import dev.logros.ui.design.PillEmphasis
import dev.logros.ui.resources.Res
import dev.logros.ui.resources.allDrawableResources
import dev.logros.ui.resources.console_generic
import org.jetbrains.compose.resources.painterResource

/**
 * Una consola o plataforma: [icon] la identifica (une «PS5» y «PlayStation 5») y [art] es el dibujo que lleva; sin
 * [art], el mando genérico.
 */
internal data class ConsoleBadge(val label: String, val icon: String?, val art: String? = icon)

internal fun consoleBadges(platform: Platform, subPlatform: String?): List<ConsoleBadge> {
    val consoles = subPlatform?.takeIf { it.isNotBlank() } ?: if (platform == Platform.STEAM) "PC" else return emptyList()
    return consoles.split(',').map(String::trim).filter(String::isNotEmpty).map { value ->
        when (value.lowercase()) {
            "pspc", "pc (microsoft windows)", "windows" -> "PC"
            "psvita" -> "PS Vita"
            "xboxseries" -> "Xbox Series X|S"
            "xboxone" -> "Xbox One"
            "xbox360" -> "Xbox 360"
            "mobile", "ios", "android" -> "Móvil"
            else -> value
        }
    }.distinctBy(String::lowercase).map { label ->
        val icon = consoleIcons[label.lowercase()]
        ConsoleBadge(label, icon, icon ?: consoleArtOnly[label.lowercase()])
    }
}

@Composable
internal fun ConsoleBadges(consoles: List<ConsoleBadge>) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        consoles.forEach { console ->
            val icon = Res.allDrawableResources["console_${console.art}"] ?: Res.drawable.console_generic
            Pill(console.label, emphasis = PillEmphasis.MUTED, leading = {
                Image(painterResource(icon), contentDescription = null, modifier = Modifier.size(18.dp))
            })
        }
    }
}

// Mismos nombres de plataforma y recursos que PlatformAssets y ProfileLogic en Windows.
private val consoleIcons = mapOf(
    "ps5" to "ps5",
    "playstation 5" to "ps5",
    "ps4" to "ps4",
    "playstation 4" to "ps4",
    "ps3" to "ps3",
    "playstation 3" to "ps3",
    "ps vita" to "psvita",
    "psvita" to "psvita",
    "playstation vita" to "psvita",
    "psp" to "psp",
    "playstation portable" to "psp",
    "ps2" to "ps2",
    "playstation 2" to "ps2",
    "ps1" to "ps1",
    "psx" to "ps1",
    "playstation" to "ps1",
    "xbox series x|s" to "xboxseries",
    "xbox one" to "xboxone",
    "xbox 360" to "xbox360",
    "xbox" to "xbox",
    "pc" to "pc",
    "móvil" to "mobile",
    "steam" to "steam",
    "nintendo switch" to "switch",
    "switch" to "switch",
    "nintendo switch 2" to "switch2",
    "switch 2" to "switch2",
    "nes/famicom" to "nes",
    "nes" to "nes",
    "famicom disk system" to "fds",
    "snes/super famicom" to "snes",
    "snes" to "snes",
    "nintendo 64" to "n64",
    "gamecube" to "gc",
    "wii" to "wii",
    "wii u" to "wiiu",
    "game boy" to "gb",
    "game boy color" to "gbc",
    "game boy advance" to "gba",
    "nintendo ds" to "ds",
    "nintendo dsi" to "dsi",
    "nintendo 3ds" to "3ds",
    "pokemon mini" to "mini",
    "pokémon mini" to "mini",
    "virtual boy" to "vb",
    "game & watch" to "g_and_w",
    "sg-1000" to "sg1k",
    "master system" to "sms",
    "genesis/mega drive" to "md",
    "mega drive" to "md",
    "sega cd" to "scd",
    "32x" to "32x",
    "saturn" to "sat",
    "dreamcast" to "dc",
    "game gear" to "gg",
    "pc-8000/8800" to "8088",
    "pc-9800" to "9800",
    "pc engine/turbografx-16" to "pce",
    "pc engine cd/turbografx-cd" to "pccd",
    "pc-fx" to "pc_fx",
    "neo geo cd" to "ngcd",
    "neo geo pocket" to "ngp",
    "atari 2600" to "2600",
    "atari 5200" to "5200",
    "atari 7800" to "7800",
    "atari jaguar" to "jag",
    "atari jaguar cd" to "jcd",
    "atari lynx" to "lynx",
    "atari st" to "ast",
    "3do interactive multiplayer" to "3do",
    "amiga" to "amiga",
    "amstrad cpc" to "cpc",
    "apple ii" to "a2",
    "arcade" to "arc",
    "arcadia 2001" to "a2001",
    "arduboy" to "ard",
    "cd-i" to "cd_i",
    "colecovision" to "cv",
    "commodore 64" to "c64",
    "dos" to "dos",
    "elektor tv games computer" to "elek",
    "fairchild channel f" to "chf",
    "intellivision" to "intv",
    "interton vc 4000" to "vc4000",
    "magnavox odyssey 2" to "mo2",
    "mega duck" to "duck",
    "msx" to "msx",
    "pico-8" to "pico_8",
    "standalone" to "exe",
    "uzebox" to "uze",
    "vectrex" to "vect",
    "wasm-4" to "wasm4",
    "watara supervision" to "wsv",
    "wonderswan" to "ws",
)

/** Con el dibujo de otra pero distintas a la vista: no se unen con ella (Mac y Linux no son «PC»). */
private val consoleArtOnly = mapOf(
    "mac" to "pc",
    "linux" to "pc",
)
