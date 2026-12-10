package dev.logros.ui.design

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import dev.logros.ui.theme.Logros

@Composable
fun LogrosBackground(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxSize().background(Logros.palette.background))
}
