package com.readnovel.app.reader

import android.content.res.Resources
import android.util.TypedValue
import androidx.compose.ui.graphics.toArgb
import com.readnovel.app.core.model.ReadingSettings
import com.readnovel.app.core.model.ThemePalette
import com.readnovel.app.data.FontManager

/** Single source of truth for how reading settings map to concrete layout/drawing values. */
fun buildReaderStyle(
    settings: ReadingSettings,
    palette: ThemePalette,
    resources: Resources,
    fontManager: FontManager,
): ReaderStyle {
    val fontPx = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, settings.fontSizeSp, resources.displayMetrics)
    return ReaderStyle(
        textColor = palette.text.toArgb(),
        fontSizePx = fontPx,
        lineHeightMult = settings.lineHeight.coerceIn(1.05f, 2.5f),
        paragraphSpacingPx = settings.paragraphSpacingEm.coerceIn(0f, 3f) * fontPx,
        firstLineIndentPx = settings.firstLineIndentEm.coerceIn(0f, 5f) * fontPx,
        typeface = fontManager.typeface(settings.fontId),
    )
}
