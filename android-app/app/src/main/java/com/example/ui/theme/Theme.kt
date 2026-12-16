package com.example.ui.theme

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

val LocalRomanticPalette = staticCompositionLocalOf { romanticPaletteForLevel(0) }

private val RomanticShapes = Shapes(
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(26.dp)
)

@Composable
fun MyApplicationTheme(
    neglectLevel: Int = 0,
    content: @Composable () -> Unit
) {
    val target = romanticPaletteForLevel(neglectLevel)
    val animSpec = tween<Color>(durationMillis = 1200)
    val floatSpec = tween<Float>(durationMillis = 1200)

    val bgTop by animateColorAsState(target.bgTop, animSpec, label = "bgTop")
    val bgMid by animateColorAsState(target.bgMid, animSpec, label = "bgMid")
    val bgBot by animateColorAsState(target.bgBot, animSpec, label = "bgBot")
    val surfaceCard by animateColorAsState(target.surfaceCard, animSpec, label = "surfaceCard")
    val surfaceSolid by animateColorAsState(target.surfaceSolid, animSpec, label = "surfaceSolid")
    val surfaceSoft by animateColorAsState(target.surfaceSoft, animSpec, label = "surfaceSoft")
    val surfacePetal by animateColorAsState(target.surfacePetal, animSpec, label = "surfacePetal")
    val borderSoft by animateColorAsState(target.borderSoft, animSpec, label = "borderSoft")
    val borderRose by animateColorAsState(target.borderRose, animSpec, label = "borderRose")
    val rosePrimary by animateColorAsState(target.rosePrimary, animSpec, label = "rosePrimary")
    val roseDeep by animateColorAsState(target.roseDeep, animSpec, label = "roseDeep")
    val roseLight by animateColorAsState(target.roseLight, animSpec, label = "roseLight")
    val btnGradStart by animateColorAsState(target.btnGradStart, animSpec, label = "btnGradStart")
    val btnGradEnd by animateColorAsState(target.btnGradEnd, animSpec, label = "btnGradEnd")
    val textMain by animateColorAsState(target.textMain, animSpec, label = "textMain")
    val textSecondary by animateColorAsState(target.textSecondary, animSpec, label = "textSecondary")
    val textMuted by animateColorAsState(target.textMuted, animSpec, label = "textMuted")
    val haloTop by animateColorAsState(target.haloTop, animSpec, label = "haloTop")
    val haloBottom by animateColorAsState(target.haloBottom, animSpec, label = "haloBottom")
    val webStroke by animateColorAsState(target.webStroke, animSpec, label = "webStroke")

    val webOpacity by animateFloatAsState(target.webOpacity, floatSpec, label = "webOpacity")
    val vignetteOpacity by animateFloatAsState(target.vignetteOpacity, floatSpec, label = "vignetteOpacity")
    val petalDesaturation by animateFloatAsState(target.petalDesaturation, floatSpec, label = "petalDesat")

    val animatedPalette = RomanticPalette(
        neglectLevel = target.neglectLevel,
        bgTop = bgTop,
        bgMid = bgMid,
        bgBot = bgBot,
        surfaceCard = surfaceCard,
        surfaceSolid = surfaceSolid,
        surfaceSoft = surfaceSoft,
        surfacePetal = surfacePetal,
        borderSoft = borderSoft,
        borderRose = borderRose,
        rosePrimary = rosePrimary,
        roseDeep = roseDeep,
        roseLight = roseLight,
        btnGradStart = btnGradStart,
        btnGradEnd = btnGradEnd,
        textMain = textMain,
        textSecondary = textSecondary,
        textMuted = textMuted,
        haloTop = haloTop,
        haloBottom = haloBottom,
        webStroke = webStroke,
        webOpacity = webOpacity,
        vignetteOpacity = vignetteOpacity,
        petalDesaturation = petalDesaturation,
        isDark = target.isDark
    )

    val colorScheme = if (target.isDark) {
        darkColorScheme(
            primary = rosePrimary,
            onPrimary = Color(0xFF25232F),
            primaryContainer = roseLight,
            onPrimaryContainer = roseDeep,
            secondary = roseDeep,
            onSecondary = Color(0xFF25232F),
            secondaryContainer = surfacePetal,
            onSecondaryContainer = textMain,
            tertiary = SageOnline,
            onTertiary = Color.White,
            background = bgMid,
            onBackground = textMain,
            surface = surfaceSolid,
            onSurface = textMain,
            surfaceVariant = surfaceSoft,
            onSurfaceVariant = textSecondary,
            outline = borderRose,
            outlineVariant = borderSoft,
            error = Color(0xFFE5738E),
            onError = Color.White
        )
    } else {
        lightColorScheme(
            primary = rosePrimary,
            onPrimary = Color.White,
            primaryContainer = roseLight,
            onPrimaryContainer = roseDeep,
            secondary = roseDeep,
            onSecondary = Color.White,
            secondaryContainer = surfacePetal,
            onSecondaryContainer = textMain,
            tertiary = SageOnline,
            onTertiary = Color.White,
            background = bgMid,
            onBackground = textMain,
            surface = surfaceSolid,
            onSurface = textMain,
            surfaceVariant = surfaceSoft,
            onSurfaceVariant = textSecondary,
            outline = borderRose,
            outlineVariant = borderSoft,
            error = RoseError,
            onError = Color.White
        )
    }

    CompositionLocalProvider(LocalRomanticPalette provides animatedPalette) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = Typography,
            shapes = RomanticShapes,
            content = content
        )
    }
}
