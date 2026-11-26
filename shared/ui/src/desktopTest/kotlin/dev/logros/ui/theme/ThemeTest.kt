package dev.logros.ui.theme

import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.text.font.FontWeight
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class ThemeTest {
    @Test
    fun paletteFollowsModeAndAccent() = runComposeUiTest {
        var a: LogrosPalette? = null
        var b: LogrosPalette? = null
        setContent {
            LogrosTheme(mode = ThemeMode.DARK, accent = AccentColor.VERDE) { a = Logros.palette }
            LogrosTheme(mode = ThemeMode.LIGHT) { b = Logros.palette }
        }
        assertTrue(a!!.isDark)
        assertEquals(AccentColor.VERDE, a!!.accent)
        assertTrue(!b!!.isDark)
        assertEquals(AccentColor.MORADO, b!!.accent)
    }

    @Test
    fun everyAccentIsReadableInBothModes() {
        for (dark in listOf(false, true)) {
            for (accent in AccentColor.entries) {
                val p = paletteFor(dark, accent)
                val tag = "dark=$dark accent=$accent"
                val bg = p.background
                val surface = p.surface.compositeOver(bg)
                val soft = p.accentSoft.compositeOver(bg)
                fun check(name: String, min: Float, fg: androidx.compose.ui.graphics.Color, on: androidx.compose.ui.graphics.Color) {
                    val r = contrastRatio(fg, on)
                    assertTrue(r >= min, "$name $tag ratio=$r < $min")
                }
                check("text/bg", 7f, p.text, bg)
                check("muted/bg", 4.5f, p.textMuted, bg)
                check("muted/surface", 4.5f, p.textMuted, surface)
                check("onAccent/fill", 4.5f, p.onAccent, p.accentFill)
                check("line/bg", 3f, p.accentLine, bg)
                check("text/soft", 4.5f, p.text, soft)
            }
        }
    }

    @Test
    fun typeUsesInterBold() = runComposeUiTest {
        var type: LogrosType? = null
        setContent { type = rememberLogrosType() }
        val t = type!!
        assertEquals(FontWeight.Bold, t.display.fontWeight)
        assertNotNull(t.display.fontFamily)
        assertEquals(t.body.fontFamily, t.display.fontFamily)
    }

    @Test
    fun frameTabTextIsLegibleOnEveryPlatform() {
        for (dark in listOf(false, true)) {
            val pal = paletteFor(dark, AccentColor.MORADO)
            for (pl in dev.logros.core.model.Platform.entries) {
                val r = contrastRatio(pal.onFrameOf(pl), pal.frameOf(pl))
                assertTrue(r >= 4.5f, "tab on $pl dark=$dark ratio=$r")
            }
        }
    }
}
