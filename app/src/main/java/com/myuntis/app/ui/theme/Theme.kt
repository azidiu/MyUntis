package com.myuntis.app.ui.theme

import android.app.Activity
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat

// =============================================================
// LIGHT COLOR SCHEME
// =============================================================
// Each color role has a specific semantic meaning in Material 3.
// Primary = main interactive elements
// Container = background for grouped elements
// On* = foreground color placed ON TOP of the named background
// =============================================================
private val LightColorScheme = lightColorScheme(
    // Primary blue
    primary = Blue40,                        // #1565C0 - Buttons, FAB
    onPrimary = SurfaceLight,                // White text on blue buttons
    primaryContainer = Blue90,               // #DBE4FF - Light blue containers
    onPrimaryContainer = Blue10,             // Dark text on light blue

    // Secondary indigo
    secondary = Indigo40,                    // #5C6BC0 - Secondary actions
    onSecondary = SurfaceLight,
    secondaryContainer = Indigo90,           // #DEE0FF
    onSecondaryContainer = Indigo10,

    // Tertiary cyan
    tertiary = Cyan40,                       // #00ACC1 - Accents/highlights
    onTertiary = SurfaceLight,
    tertiaryContainer = Cyan90,              // #B3EEFF
    onTertiaryContainer = Cyan10,

    // Error red
    error = Red40,
    onError = SurfaceLight,
    errorContainer = Red90,
    onErrorContainer = Red10,

    // Backgrounds & Surfaces
    background = BlueGrey99,                 // #F8F9FF - Very light blue-white
    onBackground = BlueGrey10,               // Near-black text

    surface = SurfaceLight,                  // White cards
    onSurface = BlueGrey10,
    surfaceVariant = SurfaceVariantLight,    // #E3E8F0 - Slightly tinted
    onSurfaceVariant = BlueGrey40,

    // Other
    outline = BlueGrey80,                    // Borders, dividers
    outlineVariant = BlueGrey90,             // Subtle borders
    scrim = BlueGrey10,                      // Modal backdrop
    inverseSurface = BlueGrey20,             // For snackbars
    inverseOnSurface = BlueGrey95,
    inversePrimary = Blue80
)

// =============================================================
// DARK COLOR SCHEME
// =============================================================
// In dark mode, lighter shades become the "active" colors
// because they stand out against the dark background.
// =============================================================
private val DarkColorScheme = darkColorScheme(
    primary = Blue80,                        // #AFC6FF - Lighter blue for dark mode
    onPrimary = Blue20,                      // Dark blue text on light blue button
    primaryContainer = Blue30,               // #1A4B9E - Container in dark mode
    onPrimaryContainer = Blue90,             // Light text on dark container

    secondary = Indigo80,
    onSecondary = Indigo20,
    secondaryContainer = Indigo30,
    onSecondaryContainer = Indigo90,

    tertiary = Cyan80,
    onTertiary = Cyan20,
    tertiaryContainer = Cyan30,
    onTertiaryContainer = Cyan90,

    error = Red80,
    onError = Red20,
    errorContainer = Red20,
    onErrorContainer = Red90,

    background = BlueGrey10,                 // #101C2B - Deep blue-dark background
    onBackground = BlueGrey90,               // Light text

    surface = SurfaceDark,                   // #1A1C1E - Dark cards
    onSurface = BlueGrey90,
    surfaceVariant = SurfaceVariantDark,     // #42474E
    onSurfaceVariant = BlueGrey80,

    outline = BlueGrey40,
    outlineVariant = BlueGrey30,
    scrim = BlueGrey10,
    inverseSurface = BlueGrey90,
    inverseOnSurface = BlueGrey20,
    inversePrimary = Blue40
)

// =============================================================
// MAIN THEME COMPOSABLE
// =============================================================
// This is the single entry point for all theming in the app.
// It wraps the entire app content and provides the theme.
//
// Parameters:
// - darkTheme: override system setting (used for manual toggle)
// - dynamicColor: use wallpaper colors on Android 12+ devices
// - content: the app's UI content (lambda)
// =============================================================
@Composable
fun MyUntisTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = true,
    weatherCondition: com.myuntis.app.domain.model.WeatherCondition? = null,
    weatherIsDay: Boolean = true,
    seasonTheme: com.myuntis.app.domain.model.SeasonTheme? = null,
    content: @Composable () -> Unit
) {
    val personalizationActive = weatherCondition != null || seasonTheme != null
    val colorScheme = when {
        personalizationActive -> adaptiveColorScheme(
            darkTheme = darkTheme,
            weatherCondition = weatherCondition,
            weatherIsDay = weatherIsDay,
            seasonTheme = seasonTheme
        )
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            val context = LocalContext.current
            if (darkTheme) dynamicDarkColorScheme(context)
            else dynamicLightColorScheme(context)
        }
        darkTheme -> DarkColorScheme
        else -> LightColorScheme
    }

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as Activity).window
            window.statusBarColor = colorScheme.surface.toArgb()
            WindowCompat.getInsetsController(window, view)
                .isAppearanceLightStatusBars = !darkTheme
        }
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = MyUntisTypography,
        content = content
    )
}

private fun adaptiveColorScheme(
    darkTheme: Boolean,
    weatherCondition: com.myuntis.app.domain.model.WeatherCondition?,
    weatherIsDay: Boolean,
    seasonTheme: com.myuntis.app.domain.model.SeasonTheme?
): androidx.compose.material3.ColorScheme {
    // Weather takes precedence on atmosphere if enabled; Season provides holiday/time-of-year palette
    val key = when (weatherCondition) {
        com.myuntis.app.domain.model.WeatherCondition.SNOW -> "SNOW"
        com.myuntis.app.domain.model.WeatherCondition.RAIN,
        com.myuntis.app.domain.model.WeatherCondition.STORM -> "RAIN"
        com.myuntis.app.domain.model.WeatherCondition.FOG,
        com.myuntis.app.domain.model.WeatherCondition.CLOUDY -> if (seasonTheme != null) seasonTheme.name else "CLOUDY"
        com.myuntis.app.domain.model.WeatherCondition.CLEAR -> if (!weatherIsDay) "NIGHT" else (seasonTheme?.name ?: "SUNNY")
        null -> seasonTheme?.name ?: "DEFAULT"
    }

    return if (!darkTheme) {
        when (key) {
            "CHRISTMAS" -> LightColorScheme.copy(
                primary = androidx.compose.ui.graphics.Color(0xFF1B5E20),
                onPrimary = androidx.compose.ui.graphics.Color.White,
                primaryContainer = androidx.compose.ui.graphics.Color(0xFFC8E6C9),
                onPrimaryContainer = androidx.compose.ui.graphics.Color(0xFF0A2E0D),
                secondary = androidx.compose.ui.graphics.Color(0xFFB71C1C),
                secondaryContainer = androidx.compose.ui.graphics.Color(0xFFFFDAD6),
                onSecondaryContainer = androidx.compose.ui.graphics.Color(0xFF410002),
                tertiary = androidx.compose.ui.graphics.Color(0xFF9C6F00),
                tertiaryContainer = androidx.compose.ui.graphics.Color(0xFFFFE7A3),
                background = androidx.compose.ui.graphics.Color(0xFFFDFBF6),
                surface = androidx.compose.ui.graphics.Color(0xFFFFFFFF),
                surfaceVariant = androidx.compose.ui.graphics.Color(0xFFEDE8DC)
            )
            "EASTER", "SPRING" -> LightColorScheme.copy(
                primary = androidx.compose.ui.graphics.Color(0xFF2E7D32),
                primaryContainer = androidx.compose.ui.graphics.Color(0xFFD6F5D6),
                onPrimaryContainer = androidx.compose.ui.graphics.Color(0xFF0F3813),
                secondary = androidx.compose.ui.graphics.Color(0xFFAB47BC),
                secondaryContainer = androidx.compose.ui.graphics.Color(0xFFF6D9FC),
                onSecondaryContainer = androidx.compose.ui.graphics.Color(0xFF3A0047),
                tertiary = androidx.compose.ui.graphics.Color(0xFFEF6C00),
                tertiaryContainer = androidx.compose.ui.graphics.Color(0xFFFFE0B2),
                background = androidx.compose.ui.graphics.Color(0xFFF8FBF7),
                surfaceVariant = androidx.compose.ui.graphics.Color(0xFFE7EFE4)
            )
            "SUMMER_CHILL", "SUNNY" -> LightColorScheme.copy(
                primary = androidx.compose.ui.graphics.Color(0xFFD86018),
                primaryContainer = androidx.compose.ui.graphics.Color(0xFFFFE2CC),
                onPrimaryContainer = androidx.compose.ui.graphics.Color(0xFF3E1600),
                secondary = androidx.compose.ui.graphics.Color(0xFF00838F),
                secondaryContainer = androidx.compose.ui.graphics.Color(0xFFC5F2F6),
                onSecondaryContainer = androidx.compose.ui.graphics.Color(0xFF002A2E),
                tertiary = androidx.compose.ui.graphics.Color(0xFFF9A825),
                tertiaryContainer = androidx.compose.ui.graphics.Color(0xFFFFF0C2),
                background = androidx.compose.ui.graphics.Color(0xFFFFFAF2),
                surfaceVariant = androidx.compose.ui.graphics.Color(0xFFF4EAE0)
            )
            "AUTUMN" -> LightColorScheme.copy(
                primary = androidx.compose.ui.graphics.Color(0xFFBF4E14),
                primaryContainer = androidx.compose.ui.graphics.Color(0xFFFFDCC8),
                onPrimaryContainer = androidx.compose.ui.graphics.Color(0xFF3B1200),
                secondary = androidx.compose.ui.graphics.Color(0xFF6D4C41),
                secondaryContainer = androidx.compose.ui.graphics.Color(0xFFEFE0DA),
                tertiary = androidx.compose.ui.graphics.Color(0xFF558B2F),
                background = androidx.compose.ui.graphics.Color(0xFFFDF8F4),
                surfaceVariant = androidx.compose.ui.graphics.Color(0xFFEFE5DC)
            )
            "SNOW", "WINTER" -> LightColorScheme.copy(
                primary = androidx.compose.ui.graphics.Color(0xFF0277BD),
                primaryContainer = androidx.compose.ui.graphics.Color(0xFFD4EEFF),
                onPrimaryContainer = androidx.compose.ui.graphics.Color(0xFF002944),
                secondary = androidx.compose.ui.graphics.Color(0xFF4A6572),
                secondaryContainer = androidx.compose.ui.graphics.Color(0xFFDCEAF0),
                background = androidx.compose.ui.graphics.Color(0xFFF3F9FD),
                surfaceVariant = androidx.compose.ui.graphics.Color(0xFFDFECF4)
            )
            "RAIN" -> LightColorScheme.copy(
                primary = androidx.compose.ui.graphics.Color(0xFF2C5E8A),
                primaryContainer = androidx.compose.ui.graphics.Color(0xFFD5E4F5),
                onPrimaryContainer = androidx.compose.ui.graphics.Color(0xFF0D253B),
                secondary = androidx.compose.ui.graphics.Color(0xFF455A64),
                secondaryContainer = androidx.compose.ui.graphics.Color(0xFFDCE4E8),
                background = androidx.compose.ui.graphics.Color(0xFFF2F6FA),
                surfaceVariant = androidx.compose.ui.graphics.Color(0xFFE0E6EE)
            )
            "CLOUDY" -> LightColorScheme.copy(
                primary = androidx.compose.ui.graphics.Color(0xFF3E648A),
                primaryContainer = androidx.compose.ui.graphics.Color(0xFFDCE6F2),
                background = androidx.compose.ui.graphics.Color(0xFFF5F7FA),
                surfaceVariant = androidx.compose.ui.graphics.Color(0xFFE4E8EE)
            )
            "NIGHT" -> LightColorScheme.copy(
                primary = androidx.compose.ui.graphics.Color(0xFF283593),
                primaryContainer = androidx.compose.ui.graphics.Color(0xFFDCE0FF),
                secondary = androidx.compose.ui.graphics.Color(0xFF5E35B1),
                background = androidx.compose.ui.graphics.Color(0xFFF4F5FC)
            )
            else -> LightColorScheme
        }
    } else {
        when (key) {
            "CHRISTMAS" -> DarkColorScheme.copy(
                primary = androidx.compose.ui.graphics.Color(0xFF81C784),
                onPrimary = androidx.compose.ui.graphics.Color(0xFF0B3010),
                primaryContainer = androidx.compose.ui.graphics.Color(0xFF1B4D20),
                onPrimaryContainer = androidx.compose.ui.graphics.Color(0xFFC8E6C9),
                secondary = androidx.compose.ui.graphics.Color(0xFFEF9A9A),
                secondaryContainer = androidx.compose.ui.graphics.Color(0xFF691B1B),
                tertiary = androidx.compose.ui.graphics.Color(0xFFFFD54F),
                background = androidx.compose.ui.graphics.Color(0xFF111813),
                surface = androidx.compose.ui.graphics.Color(0xFF18201B),
                surfaceVariant = androidx.compose.ui.graphics.Color(0xFF2A352D)
            )
            "EASTER", "SPRING" -> DarkColorScheme.copy(
                primary = androidx.compose.ui.graphics.Color(0xFF8FD997),
                onPrimary = androidx.compose.ui.graphics.Color(0xFF0E3814),
                primaryContainer = androidx.compose.ui.graphics.Color(0xFF1E4F24),
                secondary = androidx.compose.ui.graphics.Color(0xFFE1BEE7),
                secondaryContainer = androidx.compose.ui.graphics.Color(0xFF4A2557),
                background = androidx.compose.ui.graphics.Color(0xFF121A14),
                surface = androidx.compose.ui.graphics.Color(0xFF1A221C)
            )
            "SUMMER_CHILL", "SUNNY" -> DarkColorScheme.copy(
                primary = androidx.compose.ui.graphics.Color(0xFFFFB77C),
                onPrimary = androidx.compose.ui.graphics.Color(0xFF451B00),
                primaryContainer = androidx.compose.ui.graphics.Color(0xFF663008),
                secondary = androidx.compose.ui.graphics.Color(0xFF80DEEA),
                secondaryContainer = androidx.compose.ui.graphics.Color(0xFF004D56),
                background = androidx.compose.ui.graphics.Color(0xFF1B1510),
                surface = androidx.compose.ui.graphics.Color(0xFF241C16),
                surfaceVariant = androidx.compose.ui.graphics.Color(0xFF3C2F26)
            )
            "AUTUMN" -> DarkColorScheme.copy(
                primary = androidx.compose.ui.graphics.Color(0xFFFFB58A),
                primaryContainer = androidx.compose.ui.graphics.Color(0xFF632B0E),
                secondary = androidx.compose.ui.graphics.Color(0xFFD7CCC8),
                background = androidx.compose.ui.graphics.Color(0xFF191310),
                surface = androidx.compose.ui.graphics.Color(0xFF231B17)
            )
            "SNOW", "WINTER" -> DarkColorScheme.copy(
                primary = androidx.compose.ui.graphics.Color(0xFF8CD3FF),
                onPrimary = androidx.compose.ui.graphics.Color(0xFF00324D),
                primaryContainer = androidx.compose.ui.graphics.Color(0xFF0E496E),
                secondary = androidx.compose.ui.graphics.Color(0xFFB0BEC5),
                background = androidx.compose.ui.graphics.Color(0xFF0E1821),
                surface = androidx.compose.ui.graphics.Color(0xFF15212C)
            )
            "RAIN" -> DarkColorScheme.copy(
                primary = androidx.compose.ui.graphics.Color(0xFF90CAF9),
                primaryContainer = androidx.compose.ui.graphics.Color(0xFF1D3B59),
                secondary = androidx.compose.ui.graphics.Color(0xFFB0BEC5),
                background = androidx.compose.ui.graphics.Color(0xFF0F161E),
                surface = androidx.compose.ui.graphics.Color(0xFF17202A)
            )
            "CLOUDY" -> DarkColorScheme.copy(
                primary = androidx.compose.ui.graphics.Color(0xFF9BBCE0),
                background = androidx.compose.ui.graphics.Color(0xFF13171D),
                surface = androidx.compose.ui.graphics.Color(0xFF1B2028)
            )
            "NIGHT" -> DarkColorScheme.copy(
                primary = androidx.compose.ui.graphics.Color(0xFF9FA8DA),
                primaryContainer = androidx.compose.ui.graphics.Color(0xFF26306B),
                secondary = androidx.compose.ui.graphics.Color(0xFFB39DDB),
                background = androidx.compose.ui.graphics.Color(0xFF0E1020),
                surface = androidx.compose.ui.graphics.Color(0xFF16192E)
            )
            else -> DarkColorScheme
        }
    }
}

// =============================================================
// CONVENIENCE EXTENSIONS
// =============================================================
// These allow us to access our custom colors that are NOT
// part of the standard Material 3 color roles.
// Usage: MaterialTheme.colorScheme.success
// =============================================================

// We can't extend ColorScheme directly, so we create a
// separate object to hold our custom semantic colors.
object MyUntisColors {
    val success = Green40
    val onSuccess = SurfaceLight
    val successContainer = Green90
    val onSuccessContainer = Green10

    val warning = Orange40
    val onWarning = SurfaceLight
    val warningContainer = Orange90
    val onWarningContainer = Orange10

    // Grade-specific colors
    val gradeExcellent = GradeExcellent
    val gradeGood = GradeGood
    val gradeSatisfactory = GradeSatisfactory
    val gradeSufficient = GradeSufficient
    val gradeFailed = GradeFailed

    // Glass colors
    val glassWhite = GlassWhite
    val glassWhiteLight = GlassWhiteLight
    val glassDark = GlassDark
    val glassPrimary = GlassPrimary
}

// Helper function: Returns appropriate grade color based on grade value
// Grade 1 = best (green), Grade 5 = worst (red)
fun gradeColor(grade: Float): androidx.compose.ui.graphics.Color {
    return when {
        grade <= 1.5f -> GradeExcellent
        grade <= 2.5f -> GradeGood
        grade <= 3.5f -> GradeSatisfactory
        grade <= 4.5f -> GradeSufficient
        else -> GradeFailed
    }
}