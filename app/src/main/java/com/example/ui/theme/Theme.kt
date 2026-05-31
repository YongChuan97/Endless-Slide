package com.example.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable

private val MinimalistColorScheme = lightColorScheme(
  primary = PureBlack,
  onPrimary = CreamyWhite,
  secondary = PureBlack,
  onSecondary = CreamyWhite,
  background = CreamyWhite,
  onBackground = PureBlack,
  surface = CreamyWhite,
  onSurface = PureBlack,
)

@Composable
fun MyApplicationTheme(
  content: @Composable () -> Unit,
) {
  MaterialTheme(
    colorScheme = MinimalistColorScheme,
    typography = Typography,
    content = content
  )
}
