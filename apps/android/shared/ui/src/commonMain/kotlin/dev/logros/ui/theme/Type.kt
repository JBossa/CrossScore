package dev.logros.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import dev.logros.ui.resources.Res
import dev.logros.ui.resources.inter_bold
import dev.logros.ui.resources.inter_regular
import dev.logros.ui.resources.inter_semibold
import org.jetbrains.compose.resources.Font

@Immutable
data class LogrosType(
    val display: TextStyle,
    val title: TextStyle,
    val number: TextStyle,
    val body: TextStyle,
    val label: TextStyle,
)

@Composable
fun rememberLogrosType(): LogrosType {
    val inter = FontFamily(
        Font(Res.font.inter_regular, FontWeight.Normal),
        Font(Res.font.inter_semibold, FontWeight.SemiBold),
        Font(Res.font.inter_bold, FontWeight.Bold),
    )
    return remember(inter) {
        LogrosType(
            display = TextStyle(fontFamily = inter, fontSize = 30.sp, lineHeight = 36.sp, letterSpacing = (-0.7).sp, fontWeight = FontWeight.Bold),
            title = TextStyle(fontFamily = inter, fontSize = 18.sp, lineHeight = 24.sp, fontWeight = FontWeight.SemiBold),
            number = TextStyle(fontFamily = inter, fontSize = 27.sp, fontWeight = FontWeight.Bold),
            body = TextStyle(fontFamily = inter, fontSize = 14.sp, lineHeight = 20.sp),
            label = TextStyle(fontFamily = inter, fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium),
        )
    }
}

val LocalType = staticCompositionLocalOf<LogrosType> { error("LogrosTheme no está presente") }

object Logros {
    val palette: LogrosPalette
        @Composable @ReadOnlyComposable get() = LocalPalette.current
    val type: LogrosType
        @Composable @ReadOnlyComposable get() = LocalType.current
}
