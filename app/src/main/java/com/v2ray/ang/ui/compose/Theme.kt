package com.v2ray.ang.ui.compose

import android.app.Activity
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.v2ray.ang.R
import androidx.compose.ui.unit.dp
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import com.v2ray.ang.AppConfig
import com.v2ray.ang.handler.MmkvManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

private val LightColor = lightColorScheme(
    primary = Color(0xFF065CE9), // NetiFay Blue
    onPrimary = Color(0xFFFFFFFF), // White
    primaryContainer = Color(0xFFEAF4FF), // Pale Blue
    onPrimaryContainer = Color(0xFF065CE9), // Deep Navy
    secondary = Color(0xFF1461F5), // Strong Blue
    onSecondary = Color(0xFFFFFFFF), // White
    secondaryContainer = Color(0xFFE6EEFF), // Very Pale Blue
    onSecondaryContainer = Color(0xFF07234F), // Navy
    tertiary = Color(0xFF009966), // Green
    onTertiary = Color(0xFFFFFFFF), // White
    tertiaryContainer = Color(0xFFA0F2D0), // Light Green
    onTertiaryContainer = Color(0xFF00201A), // Dark Teal
    error = Color(0xFFD92D20), // Red
    errorContainer = Color(0xFFFEE4E2), // Light Red
    onError = Color(0xFFFFFFFF), // White
    onErrorContainer = Color(0xFF410002), // Dark Red
    background = Color(0xFFF5F8FC), // Cool Light Gray
    onBackground = Color(0xFF112239), // Near Black
    surface = Color(0xFFFFFFFF), // Card White
    onSurface = Color(0xFF112239), // Near Black
    surfaceVariant = Color(0xFFEDF1F7), // Light Blue Gray
    onSurfaceVariant = Color(0xFF64748B), // Slate Gray
    outline = Color(0xFFB9C4CE), // Medium Gray
    outlineVariant = Color(0xFFE7EDF4), // Light Divider
    inverseSurface = Color(0xFF2A2F37), // Dark Gray
    inverseOnSurface = Color(0xFFF2F4F8), // Very Light Gray
    inversePrimary = Color(0xFF9EBEFF), // Light Blue
    scrim = Color(0xFF000000), // Black
    surfaceTint = Color(0xFF065CE9), // NetiFay Blue
    surfaceContainerLowest = Color(0xFFFFFFFF), // White
    surfaceContainerLow = Color(0xFFFAFBFD), // Near White
    surfaceContainer = Color(0xFFF5F8FC), // Page Background
    surfaceContainerHigh = Color(0xFFF0F3F8), // Light Gray
    surfaceContainerHighest = Color(0xFFE9EEF5), // Light Gray
)

private val DarkColor = darkColorScheme(
    primary = Color(0xFF59D9FF), // Light Blue
    onPrimary = Color(0xFF002A72), // Deep Navy
    primaryContainer = Color(0xFF163960), // Mid Blue
    onPrimaryContainer = Color(0xFF59D9FF), // Pale Blue
    secondary = Color(0xFF9EBEFF), // Soft Blue
    onSecondary = Color(0xFF04245C), // Navy
    secondaryContainer = Color(0xFF17376F), // Dark Blue
    onSecondaryContainer = Color(0xFF59D9FF), // Pale Blue
    tertiary = Color(0xFF83D6B5), // Mint Green
    onTertiary = Color(0xFF00382E), // Dark Teal
    tertiaryContainer = Color(0xFF005143), // Teal
    onTertiaryContainer = Color(0xFFA0F2D0), // Light Green
    error = Color(0xFFFFB4AB), // Light Red
    errorContainer = Color(0xFF93000A), // Dark Red
    onError = Color(0xFF690005), // Deep Red
    onErrorContainer = Color(0xFFFFDAD6), // Light Red
    background = Color(0xFF071529), // Near Black
    onBackground = Color(0xFFF2F7FF), // Light Gray
    surface = Color(0xFF102440), // Dark Card
    onSurface = Color(0xFFF2F7FF), // Light Gray
    surfaceVariant = Color(0xFF3A4048), // Dark Gray
    onSurfaceVariant = Color(0xFFA5BAD2), // Gray
    outline = Color(0xFF7C8794), // Medium Gray
    outlineVariant = Color(0xFF203959), // Dark Divider
    inverseSurface = Color(0xFFF2F7FF), // Light Gray
    inverseOnSurface = Color(0xFF071529), // Near Black
    inversePrimary = Color(0xFF065CE9), // NetiFay Blue
    scrim = Color(0xFF000000), // Black
    surfaceTint = Color(0xFF59D9FF), // Light Blue
    surfaceContainerLowest = Color(0xFF020D24), // Deepest
    surfaceContainerLow = Color(0xFF071D41), // Dark
    surfaceContainer = Color(0xFF102440), // Dark
    surfaceContainerHigh = Color(0xFF1E232C), // Dark
    surfaceContainerHighest = Color(0xFF262C36), // Dark
)

// Semantic Colors
val colorPing = Color(0xFF009966) // Green
val colorPingRed = Color(0xFFE5484D) // Red
val colorConfigType = Color(0xFF065CE9) // NetiFay Blue
val colorFabActive = Color(0xFF065CE9) // NetiFay Blue
val colorFabInactiveLight = Color(0xFFB9C4CE) // Light Slate
val colorFabInactiveDark = Color(0xFF5A6572) // Dark Slate
val dividerColorLight = Color(0xFFE7EDF4) // Light Divider
val dividerColorDark = Color(0xFF203959) // Dark Divider

// Toast Colors 70%
val toastNormalBgLight = Color(0xB3353A3E) // Dark Gray
val toastNormalBgDark = Color(0xB34A4F54) // Darker Gray
val toastSuccessBg = Color(0xB3388E3C) // Green
val toastErrorBg = Color(0xB3D50000) // Red
val toastInfoBg = Color(0xB33F51B5) // Indigo Blue
val toastIconCircleBg = Color(0x33FFFFFF) // Semi-transparent White
val toastTextColor = Color.White // White

object ThemeManager {
    private val _themeMode = MutableStateFlow(
        MmkvManager.decodeSettingsString(AppConfig.PREF_UI_MODE_NIGHT, "0") ?: "0"
    )
    val themeMode: StateFlow<String> = _themeMode.asStateFlow()

    private val _dynamicColorEnabled = MutableStateFlow(
        MmkvManager.decodeSettingsBool(AppConfig.PREF_DYNAMIC_COLOR, false)
    )
    val dynamicColorEnabled: StateFlow<Boolean> = _dynamicColorEnabled.asStateFlow()

    fun setThemeMode(mode: String) {
        MmkvManager.encodeSettings(AppConfig.PREF_UI_MODE_NIGHT, mode)
        _themeMode.value = mode
    }

    fun setDynamicColorEnabled(enabled: Boolean) {
        MmkvManager.encodeSettings(AppConfig.PREF_DYNAMIC_COLOR, enabled)
        _dynamicColorEnabled.value = enabled
    }

    fun refresh() {
        _themeMode.value =
            MmkvManager.decodeSettingsString(AppConfig.PREF_UI_MODE_NIGHT, "0") ?: "0"
        _dynamicColorEnabled.value =
            MmkvManager.decodeSettingsBool(AppConfig.PREF_DYNAMIC_COLOR, false)
    }
}

@Composable
fun resolveDarkTheme(): Boolean {
    val mode by ThemeManager.themeMode.collectAsState()
    return when (mode) {
        "1" -> false
        "2" -> true
        else -> isSystemInDarkTheme()
    }
}

val LocalDarkTheme = compositionLocalOf { false }

private val PersianTypography by lazy {
    val family = FontFamily(
        Font(R.font.vazirmatn_regular, FontWeight.Normal),
        Font(R.font.vazirmatn_medium, FontWeight.Medium),
        Font(R.font.vazirmatn_semibold, FontWeight.SemiBold),
        Font(R.font.vazirmatn_bold, FontWeight.Bold)
    )
    fun TextStyle.persian() = copy(fontFamily = family, letterSpacing = 0.sp)
    with(Typography()) {
        copy(
            displayLarge = displayLarge.persian(),
            displayMedium = displayMedium.persian(),
            displaySmall = displaySmall.persian(),
            headlineLarge = headlineLarge.persian(),
            headlineMedium = headlineMedium.persian(),
            headlineSmall = headlineSmall.persian(),
            titleLarge = titleLarge.persian().copy(fontWeight = FontWeight.Bold),
            titleMedium = titleMedium.persian().copy(fontWeight = FontWeight.SemiBold),
            titleSmall = titleSmall.persian().copy(fontWeight = FontWeight.SemiBold),
            bodyLarge = bodyLarge.persian(),
            bodyMedium = bodyMedium.persian().copy(lineHeight = 22.sp),
            bodySmall = bodySmall.persian().copy(fontSize = 13.sp, lineHeight = 20.sp),
            labelLarge = labelLarge.persian(),
            labelMedium = labelMedium.persian().copy(fontSize = 13.sp, lineHeight = 19.sp),
            labelSmall = labelSmall.persian().copy(fontSize = 12.sp, lineHeight = 18.sp)
        )
    }
}

@Composable
fun AppTheme(
    darkTheme: Boolean = resolveDarkTheme(),
    content: @Composable () -> Unit
) {
    val dynamicColor by ThemeManager.dynamicColorEnabled.collectAsState()
    val context = LocalContext.current
    val colorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }

        darkTheme -> DarkColor
        else -> LightColor
    }
    val snackbarController = rememberAppSnackbarController()

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val activity = view.context as? Activity ?: return@SideEffect
            val window = activity.window
            WindowCompat.getInsetsController(window, view).apply {
                isAppearanceLightStatusBars = !darkTheme
                isAppearanceLightNavigationBars = !darkTheme
            }
        }
    }

    CompositionLocalProvider(
        LocalDarkTheme provides darkTheme,
        LocalAppSnackbar provides snackbarController
    ) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = if (LocalConfiguration.current.locales[0].language == "fa") PersianTypography
                else MaterialTheme.typography,
            shapes = NetifayShapes
        ) {
            Box(modifier = Modifier.fillMaxSize()) {
                AppSnackbarBridge(controller = snackbarController)
                content()
                AppSnackbarHost(hostState = snackbarController.hostState)
            }
        }
    }
}

/**
 * Rounder than the Material defaults, so menus, dialogs and sheets share the soft
 * silhouette of the home cards instead of the stock near-square corners.
 */
private val NetifayShapes = Shapes(
    extraSmall = RoundedCornerShape(12.dp),
    small = RoundedCornerShape(16.dp),
    medium = RoundedCornerShape(20.dp),
    large = RoundedCornerShape(26.dp),
    extraLarge = RoundedCornerShape(32.dp),
)
