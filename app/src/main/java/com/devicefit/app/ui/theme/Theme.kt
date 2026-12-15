package com.devicefit.app.ui.theme

import androidx.compose.ui.graphics.Color

/**
 * 旧结果页（MainScreen.kt 中的 ResultScreen）仍直接引用这组固定色，
 * 保留下来作为回退路径，避免一次性改动整页。
 * 新首页统一走 [LocalDfColors]，不再新增这里的颜色。
 */
val Teal = Color(0xFF0F766E)
val Ink = Color(0xFF111827)
val Muted = Color(0xFF6B7280)
val Line = Color(0xFFE5E7EB)
val Canvas = Color(0xFFF5F6F8)
