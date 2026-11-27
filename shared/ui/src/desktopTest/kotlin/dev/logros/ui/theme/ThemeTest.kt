package dev.logros.ui.theme

import androidx.compose.material3.ButtonColors
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.TextFieldColors
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.text.font.FontWeight
import dev.logros.ui.components.PadButtonStyle
import dev.logros.ui.components.fieldColors
import dev.logros.ui.components.padButtonColors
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
                fun check(name: String, min: Float, fg: Color, on: Color) {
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

    /** Fondos sobre los que va texto: el de la app, la superficie de vidrio y, en oscuro, el panel de las pantallas heredadas. */
    private fun backdrops(p: LogrosPalette): Map<String, Color> = buildMap {
        put("bg", p.background)
        put("surface", p.surface.compositeOver(p.background))
        if (p.isDark) put("legacyPanel", LogrosColors.Background)
    }

    /** El trazo del acento también hace de texto (botones sin relleno, etiqueta del campo enfocado): ≥ 4,5. */
    @Test
    fun accentLineIsReadableAsText() {
        for (dark in listOf(false, true)) {
            for (accent in AccentColor.entries) {
                val p = paletteFor(dark, accent)
                backdrops(p).forEach { (name, on) ->
                    val r = contrastRatio(p.accentLine, on)
                    assertTrue(r >= 4.5f, "line/$name dark=$dark accent=$accent ratio=$r")
                }
            }
        }
    }

    private class Sample(
        val p: LogrosPalette,
        val scheme: ColorScheme,
        val content: Color,
        val filled: ButtonColors,
        val outlined: ButtonColors,
        val text: ButtonColors,
        val field: TextFieldColors,
    )

    /**
     * Lo que pinta Material con el tema es legible en cada modo y acento: el color de contenido por defecto es el
     * texto de la paleta, la tinta sobre el relleno, el texto de los botones sin relleno (trazo del acento, no el
     * relleno), los bordes de botones y campos (≥ 3:1) y las etiquetas y el cursor del campo enfocado.
     */
    @Test
    fun materialMappingIsReadable() = runComposeUiTest {
        val seen = mutableMapOf<Pair<Boolean, AccentColor>, Sample>()
        setContent {
            for (dark in listOf(false, true)) {
                for (accent in AccentColor.entries) {
                    LogrosTheme(dark = dark, accent = accent) {
                        seen[dark to accent] = Sample(
                            p = Logros.palette,
                            scheme = MaterialTheme.colorScheme,
                            content = LocalContentColor.current,
                            filled = padButtonColors(PadButtonStyle.FILLED),
                            outlined = padButtonColors(PadButtonStyle.OUTLINED),
                            text = padButtonColors(PadButtonStyle.TEXT),
                            field = fieldColors(),
                        )
                    }
                }
            }
        }
        waitForIdle()
        assertEquals(12, seen.size)
        seen.forEach { (key, s) ->
            val tag = "dark=${key.first} accent=${key.second}"
            fun check(name: String, min: Float, fg: Color, on: Color) {
                val r = contrastRatio(fg.compositeOver(on), on)
                assertTrue(r >= min, "$name $tag ratio=$r < $min")
            }
            assertEquals(s.p.text, s.content, "color de contenido $tag")
            check("onPrimary/primary", 4.5f, s.scheme.onPrimary, s.scheme.primary)
            check("filled", 4.5f, s.filled.contentColor, s.filled.containerColor)
            backdrops(s.p).forEach { (name, on) ->
                check("outlined/$name", 4.5f, s.outlined.contentColor, on)
                check("textButton/$name", 4.5f, s.text.contentColor, on)
                check("outline/$name", 3f, s.scheme.outline, on)
                check("outlineVariant/$name", 3f, s.scheme.outlineVariant, on)
                check("fieldBorder/$name", 3f, s.field.unfocusedIndicatorColor, on)
                check("fieldBorderFocused/$name", 3f, s.field.focusedIndicatorColor, on)
                check("fieldLabelFocused/$name", 4.5f, s.field.focusedLabelColor, on)
                check("fieldLabel/$name", 4.5f, s.field.unfocusedLabelColor, on)
                check("fieldText/$name", 4.5f, s.field.focusedTextColor, on)
                check("cursor/$name", 3f, s.field.cursorColor, on)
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

    /**
     * Las barras del color de la plataforma (resumen del Inicio) se distinguen (≥ 3:1) del fondo, del vidrio y de la
     * pista sobre la que se pintan.
     */
    @Test
    fun platformLinesAreVisible() {
        for (dark in listOf(false, true)) {
            for (accent in AccentColor.entries) {
                val pal = paletteFor(dark, accent)
                val backs = mapOf(
                    "bg" to pal.background,
                    "surface" to pal.surface.compositeOver(pal.background),
                    "track" to pal.track,
                )
                for (pl in dev.logros.core.model.Platform.entries) {
                    backs.forEach { (name, on) ->
                        val r = contrastRatio(pal.lineOf(pl), on)
                        assertTrue(r >= 3f, "line $pl/$name dark=$dark accent=$accent ratio=$r")
                    }
                }
            }
        }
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
