package dev.logros.ui.theme

import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.runComposeUiTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class ThemeTest {
    @Test
    fun paletteFollowsDarkFlag() = runComposeUiTest {
        var light: LogrosPalette? = null
        var dark: LogrosPalette? = null
        setContent {
            LogrosTheme(dark = false) { light = Logros.palette }
            LogrosTheme(dark = true) { dark = Logros.palette }
        }
        assertEquals(LightPalette, light)
        assertEquals(DarkPalette, dark)
    }

    @Test
    fun textIsReadableOnBothPalettes() {
        for (p in listOf(LightPalette, DarkPalette)) {
            val glassOnBg = p.glass.compositeOver(p.background)
            for (bg in listOf(p.background, glassOnBg)) {
                assertTrue(contrastRatio(p.text, bg) >= 7f, "text on $bg dark=${p.isDark}")
                assertTrue(contrastRatio(p.textMuted, bg) >= 4.5f, "muted on $bg dark=${p.isDark}")
            }
            assertTrue(contrastRatio(p.onAccent, p.accentEnd) >= 3f, "onAccent dark=${p.isDark}")
        }
    }

    /** La tinta sobre el degradado de acento (dock seleccionado, pastilla ACCENT, inicial de FramedIcon) se lee en todo él. */
    @Test
    fun onAccentIsReadableAcrossTheAccentGradient() {
        for (p in listOf(LightPalette, DarkPalette)) {
            val stops = mapOf(
                "start" to p.accentStart,
                "mid" to lerp(p.accentStart, p.accentEnd, 0.5f),
                "end" to p.accentEnd,
            )
            for ((name, bg) in stops) {
                val r = contrastRatio(p.onAccent, bg)
                assertTrue(r >= 4.5f, "onAccent on $name dark=${p.isDark} ratio=$r")
            }
        }
    }

    @Test
    fun typeUsesBundledFonts() = runComposeUiTest {
        var type: LogrosType? = null
        setContent { type = rememberLogrosType() }
        val t = type!!
        assertNotNull(t.display.fontFamily)
        assertNotNull(t.body.fontFamily)
        assertNotEquals(t.display.fontFamily, t.body.fontFamily)
    }

    @Test
    fun frameTabTextIsLegibleOnEveryPlatform() {
        for (pal in listOf(LightPalette, DarkPalette)) {
            for (pl in dev.logros.core.model.Platform.entries) {
                val r = contrastRatio(pal.onFrameOf(pl), pal.frameOf(pl))
                assertTrue(r >= 4.5f, "tab on $pl dark=${pal.isDark} ratio=$r")
            }
        }
    }
}
