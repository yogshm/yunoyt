package com.yuno

import android.app.Activity
import android.content.Context
import android.content.SharedPreferences
import android.graphics.drawable.ColorDrawable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalRippleConfiguration
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.DeviceFontFamilyName
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

val ExpressiveShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(20.dp),
    large = RoundedCornerShape(28.dp),
    extraLarge = RoundedCornerShape(32.dp),
)

/**
 * Heavy rounded face for titles (header, section titles, video titles). Pixel ships a
 * rounded sans; other devices fall back to the regular sans at the same weight.
 */
val RoundedHeavy = FontFamily(
    Font(DeviceFontFamilyName("sans-serif-rounded"), weight = FontWeight.ExtraBold),
    Font(DeviceFontFamilyName("sans-serif-rounded"), weight = FontWeight.Bold),
    Font(DeviceFontFamilyName("sans-serif"), weight = FontWeight.ExtraBold),
    Font(DeviceFontFamilyName("sans-serif"), weight = FontWeight.Bold),
)

/**
 * SF Pro Display with Yuno's weight mapping: the regular file carries W400 and W500,
 * the medium cut W600, semibold W700 and bold W800.
 */
val SfProDisplay = FontFamily(
    Font(R.font.sf_pro_display_regular, FontWeight.W400),
    Font(R.font.sf_pro_display_regular, FontWeight.W500),
    Font(R.font.sf_pro_display_medium, FontWeight.W600),
    Font(R.font.sf_pro_display_semibold, FontWeight.W700),
    Font(R.font.sf_pro_display_bold, FontWeight.W800),
)

/** Applies [family] to every style in the scale. */
private fun Typography.withFamily(family: FontFamily) = Typography(
    displayLarge = displayLarge.copy(fontFamily = family),
    displayMedium = displayMedium.copy(fontFamily = family),
    displaySmall = displaySmall.copy(fontFamily = family),
    headlineLarge = headlineLarge.copy(fontFamily = family),
    headlineMedium = headlineMedium.copy(fontFamily = family),
    headlineSmall = headlineSmall.copy(fontFamily = family),
    titleLarge = titleLarge.copy(fontFamily = family),
    titleMedium = titleMedium.copy(fontFamily = family),
    titleSmall = titleSmall.copy(fontFamily = family),
    bodyLarge = bodyLarge.copy(fontFamily = family),
    bodyMedium = bodyMedium.copy(fontFamily = family),
    bodySmall = bodySmall.copy(fontFamily = family),
    labelLarge = labelLarge.copy(fontFamily = family),
    labelMedium = labelMedium.copy(fontFamily = family),
    labelSmall = labelSmall.copy(fontFamily = family),
)

/** The default type scale, drawn in SF Pro Display rather than the system face. */
private val AppTypography = Typography().withFamily(SfProDisplay)

/**
 * BitChord's type scale (artist pages, settings), drawn in this app's face.
 * Display 34/800/−0.5, headline 22/700, title 16/600, body 16 and 14 at 400.
 */
internal val BitChordTypography = Typography(
    displayLarge = TextStyle(fontWeight = FontWeight.W800, fontSize = 34.sp, letterSpacing = (-0.5).sp),
    headlineLarge = TextStyle(fontWeight = FontWeight.W800, fontSize = 30.sp, letterSpacing = (-0.4).sp),
    headlineMedium = TextStyle(fontWeight = FontWeight.W700, fontSize = 22.sp, letterSpacing = (-0.25).sp),
    titleLarge = TextStyle(fontWeight = FontWeight.W700, fontSize = 20.sp, letterSpacing = (-0.2).sp),
    titleMedium = TextStyle(fontWeight = FontWeight.W600, fontSize = 16.sp, letterSpacing = 0.05.sp),
    bodyLarge = TextStyle(fontWeight = FontWeight.W400, fontSize = 16.sp, letterSpacing = 0.2.sp),
    bodyMedium = TextStyle(fontWeight = FontWeight.W400, fontSize = 14.sp, letterSpacing = 0.3.sp),
    labelMedium = TextStyle(fontWeight = FontWeight.W600, fontSize = 12.sp, letterSpacing = 0.25.sp),
    labelSmall = TextStyle(fontWeight = FontWeight.W600, fontSize = 11.sp, letterSpacing = 0.3.sp),
).withFamily(SfProDisplay)

/**
 * Fixed dark and light schemes: white on black, black on white.
 * No wallpaper colors and no named palettes. The container steps are the same
 * grays, so cards, sheets and the nav stay apart without taking on a tint.
 */
val YouTubeRed = Color(0xFFFF0033)

private val DarkColors = darkColorScheme(
    primary = Color.White,
    onPrimary = Color.Black,
    primaryContainer = Color(0xFF1C1C1C),
    onPrimaryContainer = Color.White,
    secondary = Color(0xFFAAAAAA),
    onSecondary = Color.Black,
    secondaryContainer = Color(0xFF272727),
    onSecondaryContainer = Color.White,
    tertiary = YouTubeRed,
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFF272727),
    onTertiaryContainer = Color.White,
    background = Color(0xFF0F0F0F),
    onBackground = Color.White,
    surface = Color(0xFF0F0F0F),
    onSurface = Color.White,
    surfaceVariant = Color(0xFF1C1C1C),
    onSurfaceVariant = Color(0xFFAAAAAA),
    outline = Color(0xFF272727),
    outlineVariant = Color(0xFF383838),
    inverseSurface = Color.White,
    inverseOnSurface = Color.Black,
    inversePrimary = Color.Black,
    surfaceDim = Color(0xFF0F0F0F),
    surfaceBright = Color(0xFF272727),
    surfaceContainerLowest = Color(0xFF0A0A0A),
    surfaceContainerLow = Color(0xFF141414),
    surfaceContainer = Color(0xFF1C1C1C),
    surfaceContainerHigh = Color(0xFF272727),
    surfaceContainerHighest = Color(0xFF383838),
)

private val AmoledDarkColors = DarkColors.copy(
    background = Color(0xFF000000),
    surface = Color(0xFF000000),
    surfaceDim = Color(0xFF000000),
    surfaceContainerLowest = Color(0xFF000000),
    surfaceContainerLow = Color(0xFF090909),
)

private val LightColors = lightColorScheme(
    primary = Color(0xFF0F0F0F),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFF2F2F2),
    onPrimaryContainer = Color(0xFF0F0F0F),
    secondary = Color(0xFF606060),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFE5E5E5),
    onSecondaryContainer = Color(0xFF0F0F0F),
    tertiary = YouTubeRed,
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFE5E5E5),
    onTertiaryContainer = Color(0xFF0F0F0F),
    background = Color.White,
    onBackground = Color(0xFF0F0F0F),
    surface = Color.White,
    onSurface = Color(0xFF0F0F0F),
    surfaceVariant = Color(0xFFF2F2F2),
    onSurfaceVariant = Color(0xFF606060),
    outline = Color(0xFFE5E5E5),
    outlineVariant = Color(0xFFD9D9D9),
    inverseSurface = Color(0xFF0F0F0F),
    inverseOnSurface = Color.White,
    inversePrimary = Color.White,
    surfaceDim = Color(0xFFD9D9D9),
    surfaceBright = Color.White,
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color(0xFFF8F8F8),
    surfaceContainer = Color(0xFFF2F2F2),
    surfaceContainerHigh = Color(0xFFE5E5E5),
    surfaceContainerHighest = Color(0xFFD9D9D9),
)

/** System, Light or Dark, plus True AMOLED Black (#000000) & bottom nav layout preferences. */
object ThemeSettings {
    private const val KEY_AMOLED = "amoled_black"
    private const val KEY_SUBS_IN_BAR = "subs_in_bottom_bar"
    private var prefs: SharedPreferences? = null

    var mode by mutableStateOf("dark")
        private set
    var amoledBlack by mutableStateOf(false)
        private set
    var showSubsInBottomBar by mutableStateOf(false)
        private set

    fun init(context: Context) {
        val p = context.getSharedPreferences("appearance", Context.MODE_PRIVATE).also { prefs = it }
        val stored = p.getString("mode", "dark")
        mode = when (stored) {
            "light", "system", "dark" -> stored
            "amoled" -> "dark"
            else -> "dark"
        }
        amoledBlack = p.getBoolean(KEY_AMOLED, stored == "amoled")
        showSubsInBottomBar = p.getBoolean(KEY_SUBS_IN_BAR, false)
    }

    fun chooseMode(value: String) {
        mode = value
        prefs?.edit()?.putString("mode", value)?.apply()
    }

    fun chooseAmoledBlack(enabled: Boolean) {
        amoledBlack = enabled
        prefs?.edit()?.putBoolean(KEY_AMOLED, enabled)?.apply()
    }

    fun chooseShowSubsInBottomBar(enabled: Boolean) {
        showSubsInBottomBar = enabled
        prefs?.edit()?.putBoolean(KEY_SUBS_IN_BAR, enabled)?.apply()
    }
}

@Composable
fun isDarkTheme(): Boolean = when (ThemeSettings.mode) {
    "light" -> false
    "dark" -> true
    else -> isSystemInDarkTheme()
}
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun YunoTheme(content: @Composable () -> Unit) {
    val dark = isDarkTheme()
    val scheme = when {
        !dark -> LightColors
        ThemeSettings.amoledBlack -> AmoledDarkColors
        else -> DarkColors
    }
    SystemBars(dark, scheme.background)
    MaterialTheme(colorScheme = scheme, shapes = ExpressiveShapes, typography = AppTypography) {
        CompositionLocalProvider(
            // No tap ripples anywhere: press feedback is the scale-down from Motion.kt.
            LocalRippleConfiguration provides null,
            // Text and icons without an explicit color follow the theme. Without this they
            // default to black, which vanished on dark surfaces (the dark-mode bug).
            LocalContentColor provides scheme.onSurface,
            // Text in its own direction, laid out as in English (see AndroidManifest's supportsRtl).
            LocalTextStyle provides LocalTextStyle.current.merge(OwnDirectionText),
            content = content,
        )
    }
}

/**
 * The layout is the English one on every phone (supportsRtl="false", Derek, 2026-10-30: nothing
 * moves on an Arabic phone), but each text runs in its own direction (Unicode's first strong
 * letter): an Arabic title right to left, so its punctuation lands where it belongs, still
 * left-aligned like the English. Compose's default gave every text the layout's direction, so an
 * Arabic title's full stop showed at its start. Every Text here reads [LocalTextStyle] (none passes
 * a typography style); text fields set the same two fields on their own [TextStyle].
 */
internal val OwnDirectionText = TextStyle(textDirection = TextDirection.Content, textAlign = TextAlign.Left)

/**
 * Whether the phone's language is written right to left (Arabic, Hebrew, Persian, Urdu…). The app's
 * layout ignores it (supportsRtl="false"), so this is read from the locale, not the layout direction.
 */
@Composable
fun rememberRtlLanguage(): Boolean {
    val locale = LocalConfiguration.current.locales[0]
    return remember(locale) { android.text.TextUtils.getLayoutDirectionFromLocale(locale) == android.view.View.LAYOUT_DIRECTION_RTL }
}

/** True while the open player scrims the status bar over its video (icon colour follows the scrim). */
object StatusBarOverVideo {
    var on by mutableStateOf(false)
    /** The Shorts tab: video under both system bars, so both bars' icons go white. */
    var shorts by mutableStateOf(false)
}

/**
 * Status/navigation bar icon colors and the window background follow the app's mode,
 * not the phone's: with Light forced on a dark-mode phone the icons would otherwise be
 * white on white (from Ledgii's SystemBars).
 */
@Composable
private fun SystemBars(dark: Boolean, windowBg: Color) {
    val view = LocalView.current
    if (view.isInEditMode) return
    val navOverVideo = StatusBarOverVideo.shorts
    val videoTopTint = VideoTopSampler.topLuminance
    SideEffect {
        val window = (view.context as? Activity)?.window ?: return@SideEffect
        val controller = WindowCompat.getInsetsController(window, view)
        controller.isAppearanceLightStatusBars = when {
            StatusBarOverVideo.shorts -> false
            StatusBarOverVideo.on -> !videoStatusUsesLightIcons(videoTopTint)
            else -> !dark
        }
        controller.isAppearanceLightNavigationBars = !dark && !navOverVideo
    }
    DisposableEffect(windowBg) {
        (view.context as? Activity)?.window?.setBackgroundDrawable(ColorDrawable(windowBg.toArgb()))
        onDispose { }
    }
}
