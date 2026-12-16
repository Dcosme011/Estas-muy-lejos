package com.example.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color

val BgTop = Color(0xFFFFFBFC)
val BgMid = Color(0xFFFDF2F5)
val BgBot = Color(0xFFF9E8EE)

val SurfaceCard = Color(0xE0FFFFFF)
val SurfaceSolid = Color(0xFFFFFFFF)
val SurfaceSoft = Color(0xFFFCF3F6)
val SurfacePetal = Color(0xFFF8E4EA)

val BorderSoft = Color(0xFFF1D6DE)
val BorderRose = Color(0xFFE6BAC7)

val RosePrimary = Color(0xFFC76B84)
val RoseGradientStart = Color(0xFFCF748D)
val RoseGradientEnd = Color(0xFFBD5E78)
val RoseDeep = Color(0xFF8E4157)
val RoseLight = Color(0xFFF6DCE3)
val RoseError = Color(0xFFBE3E5D)

val SageOnline = Color(0xFF84B59F)
val AmberSyncing = Color(0xFFE09F7D)

val TextMain = Color(0xFF482B34)
val TextSecondary = Color(0xFF7A5661)
val TextMuted = Color(0xFFA27F8A)
val ToastBackground = Color(0xF0482B34)
val ToastText = Color(0xFFFFF8FA)

@Immutable
data class RomanticPalette(
    val neglectLevel: Int,
    val bgTop: Color,
    val bgMid: Color,
    val bgBot: Color,
    val surfaceCard: Color,
    val surfaceSolid: Color,
    val surfaceSoft: Color,
    val surfacePetal: Color,
    val borderSoft: Color,
    val borderRose: Color,
    val rosePrimary: Color,
    val roseDeep: Color,
    val roseLight: Color,
    val btnGradStart: Color,
    val btnGradEnd: Color,
    val textMain: Color,
    val textSecondary: Color,
    val textMuted: Color,
    val haloTop: Color,
    val haloBottom: Color,
    val webStroke: Color,
    val webOpacity: Float,
    val vignetteOpacity: Float,
    val petalDesaturation: Float,
    val isDark: Boolean
)

/**
 * Exact 5-stage progressive palette matching styles.css:
 * 0 = normal romantic rose, 1..4 = progressive neglect/somber cobweb levels (2..5+ inactive days).
 */
fun romanticPaletteForLevel(level: Int): RomanticPalette = when (level.coerceIn(0, 4)) {
    1 -> RomanticPalette(
        neglectLevel = 1,
        bgTop = Color(0xFFF3EFF4),
        bgMid = Color(0xFFEBE7EE),
        bgBot = Color(0xFFE3E1E9),
        surfaceCard = Color(0xDBFAF8FC),
        surfaceSolid = Color(0xFFFAF8FC),
        surfaceSoft = Color(0xFFF0EDF3),
        surfacePetal = Color(0xFFEAE6EE),
        borderSoft = Color(0xFFE1DBE5),
        borderRose = Color(0xFFD6CCDC),
        rosePrimary = Color(0xFFAD8297),
        roseDeep = Color(0xFF755266),
        roseLight = Color(0xFFEFE2E9),
        btnGradStart = Color(0xFFB78BA0),
        btnGradEnd = Color(0xFF986D83),
        textMain = Color(0xFF443A46),
        textSecondary = Color(0xFF756A79),
        textMuted = Color(0xFF938998),
        haloTop = Color(0x45BCA6BC),
        haloBottom = Color(0x38AEA0B8),
        webStroke = Color(0xC74D3D52),
        webOpacity = 0.18f,
        vignetteOpacity = 0.025f,
        petalDesaturation = 0.18f,
        isDark = false
    )

    2 -> RomanticPalette(
        neglectLevel = 2,
        bgTop = Color(0xFFD9D4DF),
        bgMid = Color(0xFFCCC8D5),
        bgBot = Color(0xFFC1BFCE),
        surfaceCard = Color(0xE6EBE7F0),
        surfaceSolid = Color(0xFFEBE7F0),
        surfaceSoft = Color(0xFFE2DDE8),
        surfacePetal = Color(0xFFD8D2DF),
        borderSoft = Color(0xFFC9C2D1),
        borderRose = Color(0xFFBDB1C4),
        rosePrimary = Color(0xFF99748C),
        roseDeep = Color(0xFF63465C),
        roseLight = Color(0xFFE5DBE6),
        btnGradStart = Color(0xFFA27C94),
        btnGradEnd = Color(0xFF805C75),
        textMain = Color(0xFF3E3644),
        textSecondary = Color(0xFF625968),
        textMuted = Color(0xFF817987),
        haloTop = Color(0x408B7D99),
        haloBottom = Color(0x3B7A7793),
        webStroke = Color(0xC74D3D52),
        webOpacity = 0.32f,
        vignetteOpacity = 0.06f,
        petalDesaturation = 0.38f,
        isDark = false
    )

    3 -> RomanticPalette(
        neglectLevel = 3,
        bgTop = Color(0xFFA9A5B3),
        bgMid = Color(0xFF9996A5),
        bgBot = Color(0xFF888795),
        surfaceCard = Color(0xEBDCD8E2),
        surfaceSolid = Color(0xFFDCD8E2),
        surfaceSoft = Color(0xFFD2CEDA),
        surfacePetal = Color(0xFFC7C2D0),
        borderSoft = Color(0xFFB6B0C1),
        borderRose = Color(0xFFA9A0B5),
        rosePrimary = Color(0xFF886B85),
        roseDeep = Color(0xFF594257),
        roseLight = Color(0xFFD9CBDC),
        btnGradStart = Color(0xFF8E718B),
        btnGradEnd = Color(0xFF72546F),
        textMain = Color(0xFF352F3D),
        textSecondary = Color(0xFF554D5C),
        textMuted = Color(0xFF746D7C),
        haloTop = Color(0x385F5370),
        haloBottom = Color(0x334C506B),
        webStroke = Color(0xC74D3D52),
        webOpacity = 0.48f,
        vignetteOpacity = 0.12f,
        petalDesaturation = 0.62f,
        isDark = false
    )

    4 -> RomanticPalette(
        neglectLevel = 4,
        bgTop = Color(0xFF393341),
        bgMid = Color(0xFF302B39),
        bgBot = Color(0xFF25232F),
        surfaceCard = Color(0xF03B3443),
        surfaceSolid = Color(0xFF463E51),
        surfaceSoft = Color(0xFF4E455A),
        surfacePetal = Color(0xFF5B5065),
        borderSoft = Color(0xFF65596D),
        borderRose = Color(0xFF79667D),
        rosePrimary = Color(0xFFD09AB7),
        roseDeep = Color(0xFFECC8DC),
        roseLight = Color(0xFF5C465A),
        btnGradStart = Color(0xFF815D75),
        btnGradEnd = Color(0xFF684B64),
        textMain = Color(0xFFF3EDF4),
        textSecondary = Color(0xFFD3C7D7),
        textMuted = Color(0xFFB3A6B8),
        haloTop = Color(0x337C5C82),
        haloBottom = Color(0x304E5274),
        webStroke = Color(0xA8E2D0E2),
        webOpacity = 0.68f,
        vignetteOpacity = 0.20f,
        petalDesaturation = 0.85f,
        isDark = true
    )

    else -> RomanticPalette(
        neglectLevel = 0,
        bgTop = BgTop,
        bgMid = BgMid,
        bgBot = BgBot,
        surfaceCard = SurfaceCard,
        surfaceSolid = SurfaceSolid,
        surfaceSoft = SurfaceSoft,
        surfacePetal = SurfacePetal,
        borderSoft = BorderSoft,
        borderRose = BorderRose,
        rosePrimary = RosePrimary,
        roseDeep = RoseDeep,
        roseLight = RoseLight,
        btnGradStart = RoseGradientStart,
        btnGradEnd = RoseGradientEnd,
        textMain = TextMain,
        textSecondary = TextSecondary,
        textMuted = TextMuted,
        haloTop = Color(0x57F0BCCB),
        haloBottom = Color(0x47EBB3C3),
        webStroke = Color(0xC74D3D52),
        webOpacity = 0f,
        vignetteOpacity = 0f,
        petalDesaturation = 0f,
        isDark = false
    )
}
