package com.devicefit.app.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * P0 视觉体系（方向 B「临床报告」· A 暖纸墨绿）。
 *
 * 只做展示层：颜色 / 字阶 / 间距 / 圆角全部集中在这里，页面不再写死色值；
 * 浅色为暖纸底 + 低饱和墨绿，深色为同一套语义换值（不换名）。
 * 数字统一 tabular figure（"tnum"），系统字体自带，不引入字体文件，也不引入图表库。
 * dark 只用于图表描边等少数需要按明暗分支的地方，不要拿它当业务状态。
 */
@Immutable
data class DfColors(
    val bg: Color,
    val surface: Color,
    val surfaceAlt: Color,
    val line: Color,
    val lineStrong: Color,
    val ink: Color,
    val ink2: Color,
    val muted: Color,
    val primary: Color,
    val primaryOn: Color,
    val primaryInk: Color,
    val primarySoft: Color,
    val primaryLine: Color,
    val warn: Color,
    val warnSoft: Color,
    val danger: Color,
    val dangerSoft: Color,
    val ok: Color,
    val dark: Boolean
)

val DfLightColors = DfColors(
    bg = Color(0xFFF7F3EC),
    surface = Color(0xFFFFFCF6),
    surfaceAlt = Color(0xFFF0EAE0),
    line = Color(0xFFE8E0D4),
    lineStrong = Color(0xFFD6CBB9),
    ink = Color(0xFF20241E),
    ink2 = Color(0xFF4A4F45),
    muted = Color(0xFF6B6F62),
    primary = Color(0xFF3F6152),
    primaryOn = Color(0xFFFFFDF8),
    primaryInk = Color(0xFF2E4A3E),
    primarySoft = Color(0xFFE7EDE5),
    primaryLine = Color(0xFFC9D6C9),
    warn = Color(0xFF7E5220),
    warnSoft = Color(0xFFF7EDDD),
    danger = Color(0xFF8E4038),
    dangerSoft = Color(0xFFF6E8E3),
    ok = Color(0xFF3F6152),
    dark = false
)

val DfDarkColors = DfColors(
    bg = Color(0xFF14150F),
    surface = Color(0xFF1C1D16),
    surfaceAlt = Color(0xFF24261D),
    line = Color(0xFF2F3228),
    lineStrong = Color(0xFF41453A),
    ink = Color(0xFFE9E6DA),
    ink2 = Color(0xFFC3C1B2),
    muted = Color(0xFF9A9889),
    primary = Color(0xFF8FBF9E),
    primaryOn = Color(0xFF14231A),
    primaryInk = Color(0xFFC9E3CE),
    primarySoft = Color(0xFF1E2A1F),
    primaryLine = Color(0xFF334536),
    warn = Color(0xFFD9A46B),
    warnSoft = Color(0xFF2A2113),
    danger = Color(0xFFE39A8C),
    dangerSoft = Color(0xFF2E1B16),
    ok = Color(0xFF8FBF9E),
    dark = true
)

val LocalDfColors = staticCompositionLocalOf { DfLightColors }

/** 间距：只允许这 7 档，避免页面上出现 13.dp / 22.dp 这类随手值。 */
object DfSpace {
    val s1 = 4.dp
    val s2 = 8.dp
    val s3 = 12.dp
    val s4 = 16.dp
    val s5 = 20.dp
    val s6 = 24.dp
    val s7 = 32.dp

    /** 页面左右留白 */
    val gutter = 20.dp

    /** 区块标题上 / 下间距 */
    val sectionTop = 28.dp
    val sectionBottom = 10.dp
}

object DfRadius {
    val card = 14.dp
    val sheet = 18.dp
    val button = 12.dp
    val inner = 10.dp
    val bar = 4.dp
    val pill = 999.dp
}

/**
 * 字阶：display / h1 / h2 / h3 / body / bodySm / caption / label / micro。
 * 数字类样式带 tnum，等宽后表格与 KPI 才能纵向对齐。
 */
object DfType {

    val display = TextStyle(
        fontSize = 34.sp,
        lineHeight = 38.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = (-0.4).sp,
        fontFeatureSettings = "tnum"
    )

    val numberLarge = TextStyle(
        fontSize = 34.sp,
        lineHeight = 38.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = (-0.4).sp,
        fontFeatureSettings = "tnum"
    )

    val number = TextStyle(
        fontSize = 17.sp,
        lineHeight = 22.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = (-0.2).sp,
        fontFeatureSettings = "tnum"
    )

    val numberSmall = TextStyle(
        fontSize = 15.sp,
        lineHeight = 20.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = (-0.2).sp,
        fontFeatureSettings = "tnum"
    )

    val h1 = TextStyle(
        fontSize = 22.sp,
        lineHeight = 29.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = (-0.2).sp
    )

    val h2 = TextStyle(
        fontSize = 15.sp,
        lineHeight = 21.sp,
        fontWeight = FontWeight.SemiBold
    )

    val h3 = TextStyle(
        fontSize = 13.sp,
        lineHeight = 18.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = 0.8.sp
    )

    val body = TextStyle(
        fontSize = 13.sp,
        lineHeight = 20.sp,
        fontWeight = FontWeight.Normal
    )

    val bodySm = TextStyle(
        fontSize = 12.5.sp,
        lineHeight = 18.sp,
        fontWeight = FontWeight.Normal
    )

    val caption = TextStyle(
        fontSize = 12.sp,
        lineHeight = 17.sp,
        fontWeight = FontWeight.Normal
    )

    val label = TextStyle(
        fontSize = 11.sp,
        lineHeight = 15.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = 0.3.sp
    )

    val micro = TextStyle(
        fontSize = 10.5.sp,
        lineHeight = 14.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = 0.5.sp
    )
}

private val DfTypography = Typography(
    displaySmall = DfType.display,
    titleLarge = DfType.h1,
    titleMedium = DfType.h2,
    bodyLarge = DfType.body,
    bodyMedium = DfType.bodySm,
    labelLarge = DfType.label
)

@Composable
fun DeviceFitTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val colors = if (darkTheme) DfDarkColors else DfLightColors
    val scheme = if (darkTheme) {
        darkColorScheme(
            primary = colors.primary,
            onPrimary = colors.primaryOn,
            background = colors.bg,
            onBackground = colors.ink,
            surface = colors.surface,
            onSurface = colors.ink,
            surfaceVariant = colors.surfaceAlt,
            onSurfaceVariant = colors.muted,
            outline = colors.line,
            error = colors.danger,
            onError = colors.primaryOn
        )
    } else {
        lightColorScheme(
            primary = colors.primary,
            onPrimary = colors.primaryOn,
            background = colors.bg,
            onBackground = colors.ink,
            surface = colors.surface,
            onSurface = colors.ink,
            surfaceVariant = colors.surfaceAlt,
            onSurfaceVariant = colors.muted,
            outline = colors.line,
            error = colors.danger,
            onError = colors.primaryOn
        )
    }
    CompositionLocalProvider(LocalDfColors provides colors) {
        MaterialTheme(colorScheme = scheme, typography = DfTypography, content = content)
    }
}
