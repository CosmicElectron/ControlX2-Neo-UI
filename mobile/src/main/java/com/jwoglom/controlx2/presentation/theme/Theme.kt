package com.jwoglom.controlx2.presentation.theme

import android.app.Activity
import android.app.UiModeManager
import android.content.Context
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.text.selection.LocalTextSelectionColors
import androidx.compose.foundation.text.selection.TextSelectionColors
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import com.jwoglom.controlx2.Prefs
import com.jwoglom.controlx2.shared.design.CxColors
import com.jwoglom.controlx2.shared.design.CxDarkColors
import com.jwoglom.controlx2.shared.design.CxLightColors

enum class ThemeMode(val label: String) {
    SYSTEM("Same as phone"),
    DARK("Dark"),
    LIGHT("Light");

    companion object {
        fun fromName(name: String?): ThemeMode = values().firstOrNull { it.name == name } ?: SYSTEM
    }
}

/** The theme picked in Settings. MainActivity loads it before anything is drawn. */
object ThemeSetting {
    var mode by mutableStateOf(ThemeMode.SYSTEM)
        private set

    fun load(context: Context) {
        mode = ThemeMode.fromName(Prefs(context).themeMode())
    }

    fun set(context: Context, choice: ThemeMode) {
        mode = choice
        Prefs(context).setThemeMode(choice.name)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            // Android remembers this for the window it shows before the app has started, and for system dialogs.
            context.getSystemService(UiModeManager::class.java)?.setApplicationNightMode(
                when (choice) {
                    ThemeMode.SYSTEM -> UiModeManager.MODE_NIGHT_AUTO
                    ThemeMode.DARK -> UiModeManager.MODE_NIGHT_YES
                    ThemeMode.LIGHT -> UiModeManager.MODE_NIGHT_NO
                }
            )
        }
    }
}

val LocalCxColors = staticCompositionLocalOf { CxDarkColors }

/** Short way to the app's own colours: `Cx.colors.glucoseInRange`. */
object Cx {
    val colors: CxColors
        @Composable @ReadOnlyComposable get() = LocalCxColors.current
}

/** Material components read these, so a plain Switch or TextField already looks at home. */
private fun materialColors(c: CxColors): ColorScheme {
    val base = if (c.isDark) darkColorScheme() else lightColorScheme()
    return base.copy(
        primary = c.accent,
        onPrimary = c.onAccent,
        primaryContainer = c.accentSoft,
        onPrimaryContainer = c.onAccentSoft,
        inversePrimary = if (c.isDark) CxLightColors.accent else CxDarkColors.accent,
        secondary = c.accent,
        onSecondary = c.onAccent,
        secondaryContainer = c.accentSoft,
        onSecondaryContainer = c.onAccentSoft,
        tertiary = c.glucoseInRange,
        onTertiary = if (c.isDark) Color(0xFF04261B) else Color.White,
        tertiaryContainer = c.okSoft,
        onTertiaryContainer = c.onOkSoft,
        background = c.background,
        onBackground = c.text,
        surface = c.background,
        onSurface = c.text,
        surfaceVariant = c.surfaceInput,
        onSurfaceVariant = c.textSecondary,
        surfaceTint = Color.Transparent,
        inverseSurface = c.text,
        inverseOnSurface = c.background,
        error = c.danger,
        onError = c.onDanger,
        errorContainer = c.dangerSoft,
        onErrorContainer = c.onDangerSoft,
        outline = c.outline,
        outlineVariant = c.hairline,
        scrim = c.scrim,
        surfaceBright = c.surfaceRaised,
        surfaceDim = c.background,
        surfaceContainerLowest = c.background,
        surfaceContainerLow = c.surface,
        surfaceContainer = c.surface,
        surfaceContainerHigh = c.surfaceRaised,
        surfaceContainerHighest = c.surfaceInput,
    )
}

private val CxShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

@Composable
fun isAppInDarkTheme(): Boolean = when (ThemeSetting.mode) {
    ThemeMode.SYSTEM -> isSystemInDarkTheme()
    ThemeMode.DARK -> true
    ThemeMode.LIGHT -> false
}

@Composable
fun ControlX2Theme(
    darkTheme: Boolean = isAppInDarkTheme(),
    content: @Composable () -> Unit
) {
    val colors = if (darkTheme) CxDarkColors else CxLightColors

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window ?: return@SideEffect
            WindowCompat.getInsetsController(window, view).apply {
                isAppearanceLightStatusBars = !darkTheme
                isAppearanceLightNavigationBars = !darkTheme
            }
        }
    }

    MaterialTheme(
        colorScheme = materialColors(colors),
        typography = CxTypography,
        shapes = CxShapes,
    ) {
        CompositionLocalProvider(
            LocalCxColors provides colors,
            LocalContentColor provides colors.text,
            LocalTextSelectionColors provides TextSelectionColors(
                handleColor = colors.accent,
                backgroundColor = colors.accent.copy(alpha = 0.32f),
            ),
            content = content,
        )
    }
}
