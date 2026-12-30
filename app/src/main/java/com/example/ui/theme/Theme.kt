package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

enum class SaarthiThemeId(
    val id: String,
    val displayName: String,
    val isDark: Boolean,
    val previewBg: Color,
    val previewUserBubble: Color,
    val previewAiBubble: Color,
    val previewAccent: Color,
    val previewInput: Color,
) {
    EMBER_DARK(
        id = "ember_dark",
        displayName = "Noir",
        isDark = true,
        previewBg = DarkBackground,
        previewUserBubble = DarkBrand,
        previewAiBubble = DarkContainer,
        previewAccent = DarkBrand,
        previewInput = Color(0xFF14100A),
    ),
    SUNRISE_LIGHT(
        id = "sunrise_light",
        displayName = "Sunrise",
        isDark = false,
        previewBg = LightBackground,
        previewUserBubble = LightBrandContainer,
        previewAiBubble = Color.White,
        previewAccent = LightBrand,
        previewInput = Color(0xFFF2E1D6),
    ),
    SAGE_LIGHT(
        id = "sage_light",
        displayName = "Sage + Terracotta",
        isDark = false,
        previewBg = SageBackground,
        previewUserBubble = SageUserBubble,
        previewAiBubble = Color.White,
        previewAccent = SageAccent,
        previewInput = SageInputBar,
    ),
    LAVENDER_LIGHT(
        id = "lavender_light",
        displayName = "Lavender + Butter",
        isDark = false,
        previewBg = LavenderBackground,
        previewUserBubble = LavenderUserBubble,
        previewAiBubble = Color.White,
        previewAccent = LavenderAccent,
        previewInput = LavenderInputBar,
    );

    companion object {
        fun fromId(raw: String?): SaarthiThemeId =
            entries.firstOrNull { it.id == raw } ?: SUNRISE_LIGHT
    }
}

enum class MomoAccentTheme(
    val id: String,
    val displayName: String,
    val ringColor: Color,
    val glowColor: Color,
    val androidRingHex: String,
    val androidGlowHex: String,
) {
    GOLD(
        id = "gold",
        displayName = "Gold",
        ringColor = Color(0xFFE2AD5E),
        glowColor = Color(0xFFF4DAA0),
        androidRingHex = "#E2AD5E",
        androidGlowHex = "#F4DAA0",
    ),
    OCEAN(
        id = "ocean",
        displayName = "Ocean",
        ringColor = Color(0xFF4A90E2),
        glowColor = Color(0xFF99C8FF),
        androidRingHex = "#4A90E2",
        androidGlowHex = "#99C8FF",
    ),
    EMERALD(
        id = "emerald",
        displayName = "Emerald",
        ringColor = Color(0xFF34A876),
        glowColor = Color(0xFF8DE0B8),
        androidRingHex = "#34A876",
        androidGlowHex = "#8DE0B8",
    ),
    ROSE(
        id = "rose",
        displayName = "Rose",
        ringColor = Color(0xFFD96B8A),
        glowColor = Color(0xFFF7B4C7),
        androidRingHex = "#D96B8A",
        androidGlowHex = "#F7B4C7",
    );

    companion object {
        fun fromId(raw: String?): MomoAccentTheme =
            entries.firstOrNull { it.id.equals(raw, ignoreCase = true) } ?: GOLD
    }
}

val LocalMomoAccent = staticCompositionLocalOf { MomoAccentTheme.GOLD }

@Immutable
data class SaarthiExtras(
    val userBubble: Color,
    val onUserBubble: Color,
    val aiBubble: Color,
    val inputBar: Color,
    val accent: Color,
    val avatarBg: Color,
    val textSecondary: Color,
    val textTertiary: Color,
    val success: Color,
    val isDark: Boolean,
)

val LocalSaarthiExtras = staticCompositionLocalOf {
    SaarthiExtras(
        userBubble = LightBrandContainer,
        onUserBubble = LightTextPrimary,
        aiBubble = Color.White,
        inputBar = Color(0xFFF2E1D6),
        accent = LightBrand,
        avatarBg = LightBrand,
        textSecondary = LightTextSecondary,
        textTertiary = LightTextTertiary,
        success = SuccessGreen,
        isDark = false,
    )
}

private val EmberDarkColors: ColorScheme = darkColorScheme(
    primary = DarkBrand,
    onPrimary = DarkOnBrand,
    primaryContainer = DarkBrandContainer,
    onPrimaryContainer = DarkOnBrandContainer,
    secondary = Color(0xFFCFA260),
    onSecondary = DarkOnBrand,
    secondaryContainer = Color(0xFF2B2214),
    onSecondaryContainer = DarkOnBrandContainer,
    background = DarkBackground,
    onBackground = DarkTextPrimary,
    surface = DarkBackground,
    onSurface = DarkTextPrimary,
    surfaceVariant = DarkContainer,
    onSurfaceVariant = DarkTextSecondary,
    surfaceContainerLowest = Color(0xFF070604),
    surfaceContainerLow = Color(0xFF14100A),
    surfaceContainer = DarkContainer,
    surfaceContainerHigh = DarkRaisedContainer,
    surfaceContainerHighest = Color(0xFF2B2317),
    outline = Color(0xFF473A26),
    outlineVariant = Color(0xFF2F261A),
    error = DarkError,
    onError = Color(0xFF310B07),
)

private val SunriseLightColors: ColorScheme = lightColorScheme(
    primary = LightBrand,
    onPrimary = LightOnBrand,
    primaryContainer = LightBrandContainer,
    onPrimaryContainer = LightOnBrandContainer,
    secondary = Color(0xFFB35D33),
    onSecondary = Color.White,
    secondaryContainer = LightContainer,
    onSecondaryContainer = LightTextPrimary,
    background = LightBackground,
    onBackground = LightTextPrimary,
    surface = LightBackground,
    onSurface = LightTextPrimary,
    surfaceVariant = LightContainer,
    onSurfaceVariant = LightTextSecondary,
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color(0xFFFFF4EC),
    surfaceContainer = LightContainer,
    surfaceContainerHigh = Color(0xFFFFFFFF),
    surfaceContainerHighest = Color(0xFFF2E1D6),
    outline = Color(0xFFDFC7BA),
    outlineVariant = Color(0xFFF0DDD2),
    error = LightError,
    onError = Color.White,
)

private val SageLightColors: ColorScheme = lightColorScheme(
    primary = SageAccent,
    onPrimary = Color.White,
    primaryContainer = SageUserBubble,
    onPrimaryContainer = Color(0xFF24331F),
    secondary = Color(0xFF56734E),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFE7EDE3),
    onSecondaryContainer = Color(0xFF24331F),
    background = SageBackground,
    onBackground = Color(0xFF26231F),
    surface = SageBackground,
    onSurface = Color(0xFF26231F),
    surfaceVariant = Color(0xFFECEAE2),
    onSurfaceVariant = Color(0xFF5B564D),
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color(0xFFF0EDE5),
    surfaceContainer = Color(0xFFEBE8DF),
    surfaceContainerHigh = Color.White,
    surfaceContainerHighest = SageInputBar,
    outline = Color(0xFFCCD0C3),
    outlineVariant = Color(0xFFE1E4D9),
    error = LightError,
    onError = Color.White,
)

private val LavenderLightColors: ColorScheme = lightColorScheme(
    primary = LavenderAccent,
    onPrimary = Color.White,
    primaryContainer = LavenderUserBubble,
    onPrimaryContainer = Color(0xFF2B216B),
    secondary = Color(0xFFD6A428),
    onSecondary = Color(0xFF2A2107),
    secondaryContainer = ButterTint,
    onSecondaryContainer = Color(0xFF42340B),
    background = LavenderBackground,
    onBackground = Color(0xFF231F36),
    surface = LavenderBackground,
    onSurface = Color(0xFF231F36),
    surfaceVariant = Color(0xFFF0ECFF),
    onSurfaceVariant = Color(0xFF5F5878),
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color(0xFFF4F1FF),
    surfaceContainer = Color(0xFFEEEBFA),
    surfaceContainerHigh = Color.White,
    surfaceContainerHighest = LavenderInputBar,
    outline = Color(0xFFD2CCE8),
    outlineVariant = Color(0xFFE4E0F3),
    error = LightError,
    onError = Color.White,
)

val SaarthiShapes = Shapes(
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(30.dp),
)

@Composable
fun SaarthiTheme(
    themeId: SaarthiThemeId = SaarthiThemeId.SUNRISE_LIGHT,
    momoAccent: MomoAccentTheme = MomoAccentTheme.GOLD,
    content: @Composable () -> Unit,
) {
    val colorScheme = when (themeId) {
        SaarthiThemeId.EMBER_DARK -> EmberDarkColors
        SaarthiThemeId.SUNRISE_LIGHT -> SunriseLightColors
        SaarthiThemeId.SAGE_LIGHT -> SageLightColors
        SaarthiThemeId.LAVENDER_LIGHT -> LavenderLightColors
    }
    val extras = when (themeId) {
        SaarthiThemeId.EMBER_DARK -> SaarthiExtras(
            userBubble = DarkBrand,
            onUserBubble = DarkOnBrand,
            aiBubble = DarkContainer,
            inputBar = Color(0xFF14100A),
            accent = momoAccent.ringColor,
            avatarBg = momoAccent.ringColor,
            textSecondary = DarkTextSecondary,
            textTertiary = DarkTextTertiary,
            success = SuccessGreenDark,
            isDark = true,
        )
        SaarthiThemeId.SUNRISE_LIGHT -> SaarthiExtras(
            userBubble = LightBrandContainer,
            onUserBubble = LightTextPrimary,
            aiBubble = Color.White,
            inputBar = Color(0xFFF2E1D6),
            accent = momoAccent.ringColor,
            avatarBg = momoAccent.ringColor,
            textSecondary = LightTextSecondary,
            textTertiary = LightTextTertiary,
            success = SuccessGreen,
            isDark = false,
        )
        SaarthiThemeId.SAGE_LIGHT -> SaarthiExtras(
            userBubble = SageUserBubble,
            onUserBubble = Color(0xFF22301E),
            aiBubble = Color.White,
            inputBar = SageInputBar,
            accent = momoAccent.ringColor,
            avatarBg = momoAccent.ringColor,
            textSecondary = Color(0xFF5B564D),
            textTertiary = Color(0xFF726B61),
            success = SuccessGreen,
            isDark = false,
        )
        SaarthiThemeId.LAVENDER_LIGHT -> SaarthiExtras(
            userBubble = LavenderUserBubble,
            onUserBubble = Color(0xFF231F36),
            aiBubble = Color.White,
            inputBar = LavenderInputBar,
            accent = momoAccent.ringColor,
            avatarBg = momoAccent.ringColor,
            textSecondary = Color(0xFF5F5878),
            textTertiary = Color(0xFF756E8E),
            success = SuccessGreen,
            isDark = false,
        )
    }

    CompositionLocalProvider(
        LocalSaarthiExtras provides extras,
        LocalMomoAccent provides momoAccent,
    ) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = Typography,
            shapes = SaarthiShapes,
            content = content,
        )
    }
}
