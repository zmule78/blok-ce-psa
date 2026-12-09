package com.example.ui.theme

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.TextSelectionColors
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Shapes
import androidx.compose.material3.TextFieldColors
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat

@Immutable
data class AdaptiveColors(
    val isDark: Boolean,
    val cardContainer: Color,
    val cardElevated: Color,
    val subtleContainer: Color,
    val inputContainer: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val textMuted: Color,
    val borderSubtle: Color,
    val divider: Color,
    val brandSurface: Color,
    val brandBorder: Color,
    val brandText: Color,
    val goldSurface: Color,
    val goldBorder: Color,
    val goldText: Color,
    val emeraldSurface: Color,
    val emeraldBorder: Color,
    val emeraldText: Color,
    val amberSurface: Color,
    val amberBorder: Color,
    val amberText: Color,
    val roseSurface: Color,
    val roseBorder: Color,
    val roseText: Color,
    val danaSurface: Color,
    val danaBorder: Color,
    val danaText: Color,
    val purpleSurface: Color,
    val purpleBorder: Color,
    val purpleText: Color
)

private fun adaptiveColorsFromScheme(colorScheme: ColorScheme, isDark: Boolean): AdaptiveColors {
    return AdaptiveColors(
        isDark = isDark,
        cardContainer = colorScheme.surfaceContainerLow,
        cardElevated = colorScheme.surfaceContainer,
        subtleContainer = colorScheme.surfaceContainerHigh,
        inputContainer = colorScheme.surfaceContainerLowest,
        textPrimary = colorScheme.onSurface,
        textSecondary = colorScheme.onSurfaceVariant,
        textMuted = colorScheme.onSurfaceVariant.copy(alpha = 0.78f),
        borderSubtle = colorScheme.outlineVariant,
        divider = colorScheme.outlineVariant.copy(alpha = 0.75f),
        brandSurface = colorScheme.primaryContainer,
        brandBorder = colorScheme.primary.copy(alpha = if (isDark) 0.45f else 0.25f),
        brandText = colorScheme.onPrimaryContainer,
        goldSurface = colorScheme.tertiaryContainer,
        goldBorder = colorScheme.tertiary.copy(alpha = if (isDark) 0.48f else 0.30f),
        goldText = colorScheme.onTertiaryContainer,
        emeraldSurface = if (isDark) Color(0xFF072E23) else Emerald50,
        emeraldBorder = if (isDark) Emerald500.copy(alpha = 0.50f) else Emerald200,
        emeraldText = if (isDark) Emerald300 else Emerald700,
        amberSurface = if (isDark) Color(0xFF2D1E08) else Amber50,
        amberBorder = if (isDark) Amber600.copy(alpha = 0.50f) else Amber100,
        amberText = if (isDark) Color(0xFFFCD34D) else Amber600,
        roseSurface = colorScheme.errorContainer,
        roseBorder = colorScheme.error.copy(alpha = if (isDark) 0.48f else 0.30f),
        roseText = colorScheme.onErrorContainer,
        danaSurface = if (isDark) Color(0xFF0B2944) else DanaLight,
        danaBorder = DanaBlue.copy(alpha = if (isDark) 0.52f else 0.28f),
        danaText = if (isDark) Color(0xFF7DD3FC) else DanaDark,
        purpleSurface = if (isDark) Color(0xFF2C1346) else Purple100,
        purpleBorder = if (isDark) Color(0xFFC084FC).copy(alpha = 0.48f) else Purple700.copy(alpha = 0.24f),
        purpleText = if (isDark) Color(0xFFE9D5FF) else Purple700
    )
}

private val LightColorScheme = lightColorScheme(
    primary = Navy800,
    onPrimary = Color.White,
    primaryContainer = Sky100,
    onPrimaryContainer = Navy950,
    inversePrimary = Sky300,
    secondary = Cobalt600,
    onSecondary = Color.White,
    secondaryContainer = Sky50,
    onSecondaryContainer = Navy900,
    tertiary = Gold600,
    onTertiary = Color.White,
    tertiaryContainer = Gold100,
    onTertiaryContainer = Navy950,
    surfaceTint = Navy800,
    background = Color(0xFFF6F8FC),
    onBackground = Slate900,
    surface = Color(0xFFFAFBFD),
    onSurface = Slate900,
    surfaceVariant = Color(0xFFE9EFF9),
    onSurfaceVariant = Slate700,
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color(0xFFF2F6FC),
    surfaceContainer = Color(0xFFECF2FA),
    surfaceContainerHigh = Color(0xFFE4ECF7),
    surfaceContainerHighest = Color(0xFFD9E4F2),
    inverseSurface = Navy900,
    inverseOnSurface = Slate50,
    outline = Color(0xFF8CA1BF),
    outlineVariant = Color(0xFFD4DFEE),
    error = Rose600,
    onError = Color.White,
    errorContainer = Rose100,
    onErrorContainer = Color(0xFF881337)
)

private val DarkColorScheme = darkColorScheme(
    primary = Sky400,
    onPrimary = Navy950,
    primaryContainer = Navy800,
    onPrimaryContainer = Sky100,
    inversePrimary = Navy800,
    secondary = Cobalt500,
    onSecondary = Color.White,
    secondaryContainer = Navy900,
    onSecondaryContainer = Sky100,
    tertiary = Gold400,
    onTertiary = Navy950,
    tertiaryContainer = Color(0xFF3B2404),
    onTertiaryContainer = Gold100,
    surfaceTint = Sky400,
    background = Color(0xFF0A111F),
    onBackground = Slate50,
    surface = Color(0xFF0F182B),
    onSurface = Slate50,
    surfaceVariant = Color(0xFF192742),
    onSurfaceVariant = Slate200,
    surfaceContainerLowest = Color(0xFF060C18),
    surfaceContainerLow = Color(0xFF101B30),
    surfaceContainer = Color(0xFF15223B),
    surfaceContainerHigh = Color(0xFF1C2C4A),
    surfaceContainerHighest = Color(0xFF24375B),
    inverseSurface = Slate100,
    inverseOnSurface = Slate900,
    outline = Color(0xFF536E9E),
    outlineVariant = Color(0xFF2A3E63),
    error = Color(0xFFFB7185),
    onError = Slate950,
    errorContainer = Color(0xFF4C0519),
    onErrorContainer = Rose100
)

private val LightAdaptiveColors = adaptiveColorsFromScheme(LightColorScheme, isDark = false)

val LocalAdaptiveColors = staticCompositionLocalOf { LightAdaptiveColors }

val adaptiveColors: AdaptiveColors
    @Composable get() = LocalAdaptiveColors.current

val AppShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Composable
fun adaptiveFieldColors(): TextFieldColors {
    val ac = adaptiveColors
    val primary = MaterialTheme.colorScheme.primary
    val error = MaterialTheme.colorScheme.error
    return OutlinedTextFieldDefaults.colors(
        focusedTextColor = ac.textPrimary,
        unfocusedTextColor = ac.textPrimary,
        disabledTextColor = ac.textMuted,
        errorTextColor = ac.textPrimary,
        focusedContainerColor = ac.inputContainer,
        unfocusedContainerColor = ac.inputContainer,
        disabledContainerColor = ac.subtleContainer,
        errorContainerColor = ac.inputContainer,
        focusedBorderColor = primary,
        unfocusedBorderColor = ac.borderSubtle,
        disabledBorderColor = ac.borderSubtle.copy(alpha = 0.55f),
        errorBorderColor = error,
        focusedLabelColor = primary,
        unfocusedLabelColor = ac.textSecondary,
        disabledLabelColor = ac.textMuted,
        errorLabelColor = error,
        focusedPlaceholderColor = ac.textMuted,
        unfocusedPlaceholderColor = ac.textMuted,
        disabledPlaceholderColor = ac.textMuted,
        focusedLeadingIconColor = primary,
        unfocusedLeadingIconColor = ac.textMuted,
        disabledLeadingIconColor = ac.textMuted,
        errorLeadingIconColor = error,
        focusedTrailingIconColor = ac.textSecondary,
        unfocusedTrailingIconColor = ac.textMuted,
        disabledTrailingIconColor = ac.textMuted,
        errorTrailingIconColor = error,
        focusedSupportingTextColor = ac.textSecondary,
        unfocusedSupportingTextColor = ac.textMuted,
        errorSupportingTextColor = error,
        cursorColor = primary,
        errorCursorColor = error,
        selectionColors = TextSelectionColors(
            handleColor = primary,
            backgroundColor = primary.copy(alpha = 0.24f)
        )
    )
}

fun resolveIsDarkTheme(themeMode: AppThemeMode, systemDark: Boolean): Boolean {
    return when (themeMode) {
        AppThemeMode.SYSTEM -> systemDark
        AppThemeMode.LIGHT -> false
        AppThemeMode.DARK -> true
    }
}

private tailrec fun Context.unwrapActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.unwrapActivity()
    else -> null
}

@Composable
fun BlokCePsaTheme(
    themeMode: AppThemeMode = AppThemeMode.SYSTEM,
    darkTheme: Boolean = resolveIsDarkTheme(themeMode, isSystemInDarkTheme()),
    dynamicColor: Boolean = true,
    content: @Composable () -> Unit
) {
    val screenWidthDp = LocalConfiguration.current.screenWidthDp
    val fontScaleMultiplier = when {
        screenWidthDp in 1..359 -> 0.94f
        screenWidthDp >= 600 -> 1.05f
        else -> 1.0f
    }
    val typography = remember(fontScaleMultiplier) {
        buildResponsiveTypography(fontScaleMultiplier)
    }
    val context = LocalContext.current
    val colorScheme = remember(darkTheme, dynamicColor, context) {
        when {
            dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
                if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
            }
            darkTheme -> DarkColorScheme
            else -> LightColorScheme
        }
    }
    val adaptive = remember(colorScheme, darkTheme) {
        adaptiveColorsFromScheme(colorScheme, darkTheme)
    }

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = view.context.unwrapActivity()?.window
            if (window != null) {
                val controller = WindowCompat.getInsetsController(window, view)
                controller.isAppearanceLightStatusBars = !darkTheme
                controller.isAppearanceLightNavigationBars = !darkTheme
            }
        }
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = typography,
        shapes = AppShapes
    ) {
        CompositionLocalProvider(
            LocalAdaptiveColors provides adaptive,
            LocalContentColor provides colorScheme.onBackground
        ) {
            ProvideTextStyle(
                value = typography.bodyMedium.copy(color = colorScheme.onBackground)
            ) {
                content()
            }
        }
    }
}
