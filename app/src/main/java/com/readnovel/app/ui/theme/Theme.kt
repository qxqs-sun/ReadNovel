package com.readnovel.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

private val AppColors = lightColorScheme(
    primary = Color(0xFF8A5A2B),
    onPrimary = Color(0xFFFFFBF5),
    primaryContainer = Color(0xFFF3DFC8),
    onPrimaryContainer = Color(0xFF3A2410),
    secondary = Color(0xFF6F6254),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFEFE3D2),
    onSecondaryContainer = Color(0xFF2B2118),
    tertiary = Color(0xFF5D6B4E),
    background = Color(0xFFF7F1E3),
    onBackground = Color(0xFF2A2622),
    surface = Color(0xFFFBF6EC),
    onSurface = Color(0xFF2A2622),
    surfaceVariant = Color(0xFFEFE5D5),
    onSurfaceVariant = Color(0xFF5D554C),
    outline = Color(0xFFB8A892),
    outlineVariant = Color(0xFFDCCFBC),
    error = Color(0xFFB3261E),
    onError = Color.White,
)

private val AppTypography = Typography(
    headlineSmall = TextStyle(fontSize = 24.sp, lineHeight = 30.sp, fontWeight = FontWeight.SemiBold),
    titleLarge = TextStyle(fontSize = 20.sp, lineHeight = 26.sp, fontWeight = FontWeight.SemiBold),
    titleMedium = TextStyle(fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold),
    bodyLarge = TextStyle(fontSize = 16.sp, lineHeight = 24.sp),
    bodyMedium = TextStyle(fontSize = 14.sp, lineHeight = 20.sp),
    labelLarge = TextStyle(fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium),
)

@Composable
fun ReadNovelTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = AppColors,
        typography = AppTypography,
        content = content,
    )
}
