package io.github.joroizin.callrecorder.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.core.view.WindowCompat

private val RecallLightColorScheme = lightColorScheme(
    primary = Color(0xFF0E6B6B),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFCCEFEB),
    onPrimaryContainer = Color(0xFF062E2E),
    secondary = Color(0xFF436363),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFD6EAE9),
    onSecondaryContainer = Color(0xFF132E2E),
    tertiary = Color(0xFF3E5F8A),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFD8E7FB),
    onTertiaryContainer = Color(0xFF102845),
    background = Color(0xFFF6FAFA),
    onBackground = Color(0xFF141D1D),
    surface = Color(0xFFF6FAFA),
    onSurface = Color(0xFF141D1D),
    surfaceVariant = Color(0xFFDBE5E4),
    onSurfaceVariant = Color(0xFF425252),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFEDF4F4),
    surfaceContainer = Color(0xFFE6EFEF),
    surfaceContainerHigh = Color(0xFFDFE9E9),
    surfaceContainerHighest = Color(0xFFD7E3E3),
    outline = Color(0xFF708181),
    outlineVariant = Color(0xFFC0CECE),
    error = Color(0xFFBA1A1A),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFFDAD6),
    onErrorContainer = Color(0xFF410002),
)

private val RecallDarkColorScheme = darkColorScheme(
    primary = Color(0xFF5EEAD4),
    onPrimary = Color(0xFF003731),
    primaryContainer = Color(0xFF0B4F4B),
    onPrimaryContainer = Color(0xFFBFF7EE),
    secondary = Color(0xFFAACAC8),
    onSecondary = Color(0xFF153434),
    secondaryContainer = Color(0xFF284848),
    onSecondaryContainer = Color(0xFFCDE9E7),
    tertiary = Color(0xFFA7C8F5),
    onTertiary = Color(0xFF0F2F52),
    tertiaryContainer = Color(0xFF25456B),
    onTertiaryContainer = Color(0xFFD8E7FB),
    background = Color(0xFF0B1315),
    onBackground = Color(0xFFE2ECEC),
    surface = Color(0xFF0B1315),
    onSurface = Color(0xFFE2ECEC),
    surfaceVariant = Color(0xFF39494A),
    onSurfaceVariant = Color(0xFFAAC0C0),
    surfaceContainerLowest = Color(0xFF070E10),
    surfaceContainerLow = Color(0xFF121D20),
    surfaceContainer = Color(0xFF172427),
    surfaceContainerHigh = Color(0xFF1E2D31),
    surfaceContainerHighest = Color(0xFF27383C),
    outline = Color(0xFF7B9192),
    outlineVariant = Color(0xFF324345),
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF690005),
    errorContainer = Color(0xFF93000A),
    onErrorContainer = Color(0xFFFFDAD6),
)

private val BaseTypography = Typography()
private val RecallTypography = BaseTypography.copy(
    headlineLarge = BaseTypography.headlineLarge.copy(fontWeight = FontWeight.SemiBold),
    headlineMedium = BaseTypography.headlineMedium.copy(fontWeight = FontWeight.SemiBold),
    titleLarge = BaseTypography.titleLarge.copy(fontWeight = FontWeight.SemiBold),
    titleMedium = BaseTypography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
    labelLarge = BaseTypography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
)

@Composable
fun RecallTheme(
    themeOption: ThemeOption,
    appearanceOverride: AppearanceMode,
    useDynamicColorSetting: Boolean,
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val darkTheme = when (appearanceOverride) {
        AppearanceMode.SYSTEM -> isSystemInDarkTheme()
        AppearanceMode.LIGHT -> false
        AppearanceMode.DARK -> true
    }

    val useDynamic = when (themeOption) {
        ThemeOption.A_TEAL_WITH_TOGGLE -> useDynamicColorSetting
        ThemeOption.B_DYNAMIC_ONLY -> true
        ThemeOption.C_TEAL_ALWAYS -> false
    }

    val colorScheme = when {
        useDynamic && darkTheme -> dynamicDarkColorScheme(context)
        useDynamic -> dynamicLightColorScheme(context)
        darkTheme -> RecallDarkColorScheme
        else -> RecallLightColorScheme
    }

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = view.context.findActivity()?.window ?: return@SideEffect
            val insets = WindowCompat.getInsetsController(window, view)
            insets.isAppearanceLightStatusBars = !darkTheme
            insets.isAppearanceLightNavigationBars = !darkTheme
        }
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = RecallTypography,
        content = content,
    )
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
