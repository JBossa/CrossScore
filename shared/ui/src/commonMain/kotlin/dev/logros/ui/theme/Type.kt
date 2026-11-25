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
import dev.logros.ui.resources.cal_sans_regular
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
    val calSans = FontFamily(Font(Res.font.cal_sans_regular, FontWeight.Normal))
    val inter = FontFamily(
        Font(Res.font.inter_regular, FontWeight.Normal),
        Font(Res.font.inter_semibold, FontWeight.SemiBold),
    )
    return remember(calSans, inter) {
        LogrosType(
            display = TextStyle(fontFamily = calSans, fontSize = 28.sp),
            title = TextStyle(fontFamily = calSans, fontSize = 18.sp),
            number = TextStyle(fontFamily = calSans, fontSize = 22.sp),
            body = TextStyle(fontFamily = inter, fontSize = 14.sp, lineHeight = 20.sp),
            label = TextStyle(fontFamily = inter, fontSize = 12.sp, fontWeight = FontWeight.SemiBold),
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
