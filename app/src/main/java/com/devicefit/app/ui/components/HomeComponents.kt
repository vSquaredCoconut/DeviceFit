package com.devicefit.app.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.devicefit.app.CpuBenchmarkResult
import com.devicefit.app.DeviceProfile
import com.devicefit.app.Format
import com.devicefit.app.Recommendation
import com.devicefit.app.RecommendationItem
import com.devicefit.app.Verdict
import com.devicefit.app.ui.theme.DfRadius
import com.devicefit.app.ui.theme.DfSpace
import com.devicefit.app.ui.theme.DfType
import com.devicefit.app.ui.theme.LocalDfColors

/** 指标状态：只影响一个 6dp 圆点与微条颜色，不做整卡铺色。 */
enum class DfStatus { OK, WARN, DANGER, NEUTRAL }

@Composable
fun DfCard(
    modifier: Modifier = Modifier,
    color: Color = LocalDfColors.current.surface,
    borderColor: Color = LocalDfColors.current.line,
    content: @Composable ColumnScope.() -> Unit
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        color = color,
        shape = RoundedCornerShape(DfRadius.card),
        border = BorderStroke(1.dp, borderColor)
    ) {
        Column(content = content)
    }
}

/** 区块标题：13sp / 0.8sp 字距的弱化小标题，右侧可选跳转。 */
@Composable
fun DfSectionHeader(
    title: String,
    trailing: String? = null,
    onTrailingClick: (() -> Unit)? = null
) {
    val colors = LocalDfColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = DfSpace.sectionTop, bottom = DfSpace.sectionBottom),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title,
            modifier = Modifier.weight(1f),
            style = DfType.h3,
            color = colors.muted
        )
        if (trailing != null) {
            Text(
                text = trailing,
                style = DfType.label,
                color = if (onTrailingClick != null) colors.primary else colors.muted,
                modifier = Modifier
                    .clip(RoundedCornerShape(DfRadius.inner))
                    .clickable(enabled = onTrailingClick != null) { onTrailingClick?.invoke() }
                    .padding(horizontal = DfSpace.s1, vertical = DfSpace.s1)
            )
        }
    }
}

@Composable
fun DfStatusDot(status: DfStatus) {
    val colors = LocalDfColors.current
    val color = when (status) {
        DfStatus.OK -> colors.ok
        DfStatus.WARN -> colors.warn
        DfStatus.DANGER -> colors.danger
        DfStatus.NEUTRAL -> colors.lineStrong
    }
    Box(
        modifier = Modifier
            .size(6.dp)
            .clip(CircleShape)
            .background(color)
    )
}

/**
 * 指标格：标签 + 状态点 + 数值 + 可选微条。
 * 微条只表达"相对阈值"的量级，不画刻度，避免被读成精确百分比。
 */
@Composable
fun DfMetricCell(
    label: String,
    value: String,
    unit: String? = null,
    status: DfStatus = DfStatus.OK,
    progress: Float? = null
) {
    val colors = LocalDfColors.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .height(76.dp)
            .clip(RoundedCornerShape(DfRadius.card))
            .background(colors.surface)
            .border(1.dp, colors.line, RoundedCornerShape(DfRadius.card))
            .padding(horizontal = DfSpace.s3, vertical = 11.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = label,
                modifier = Modifier.weight(1f),
                style = DfType.label,
                color = colors.muted
            )
            DfStatusDot(status)
        }
        Spacer(Modifier.height(5.dp))
        Row(verticalAlignment = Alignment.Bottom) {
            Text(
                text = value,
                style = DfType.numberSmall,
                color = colors.ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (unit != null) {
                Spacer(Modifier.width(3.dp))
                Text(
                    text = unit,
                    style = DfType.micro,
                    color = colors.muted,
                    maxLines = 1
                )
            }
        }
        if (progress != null) {
            Spacer(Modifier.height(8.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(4.dp)
                    .clip(RoundedCornerShape(DfRadius.bar))
                    .background(colors.surfaceAlt)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(progress.coerceIn(0f, 1f))
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(DfRadius.bar))
                        .background(
                            when (status) {
                                DfStatus.WARN -> colors.warn
                                DfStatus.DANGER -> colors.danger
                                else -> colors.primary
                            }
                        )
                )
            }
        }
    }
}

/** 2×3 指标网格：把原来 6 行三列表格压成 3 行，省下约 120dp 纵向空间。 */
@Composable
fun DfMetricGrid(profile: DeviceProfile, benchmark: CpuBenchmarkResult) {
    val ramGb = Format.gb(profile.totalRamBytes)
    val availGb = Format.gb(profile.availableRamBytes)
    val storageGb = Format.gb(profile.storageAvailableBytes)
    val ramProgress = if (ramGb > 0) (availGb / ramGb).toFloat() else 0f
    val storageProgress = if (profile.storageTotalBytes > 0) {
        (profile.storageAvailableBytes.toDouble() / profile.storageTotalBytes).toFloat()
    } else 0f

    val ramStatus = when {
        profile.isLowRamDevice || availGb < 0.9 -> DfStatus.DANGER
        availGb < 1.5 -> DfStatus.WARN
        else -> DfStatus.OK
    }
    val storageStatus = if (profile.storageAvailableBytes < 700L * 1024 * 1024) {
        DfStatus.WARN
    } else {
        DfStatus.OK
    }

    Column {
        Row(horizontalArrangement = Arrangement.spacedBy(DfSpace.s3)) {
            Box(Modifier.weight(1f)) {
                DfMetricCell(
                    label = "内存",
                    value = Format.bytes(profile.availableRamBytes),
                    unit = "/ ${Format.bytes(profile.totalRamBytes)}",
                    status = ramStatus,
                    progress = ramProgress
                )
            }
            Box(Modifier.weight(1f)) {
                DfMetricCell(
                    label = "处理器",
                    value = "${profile.cpuCores} 核",
                    unit = Format.mhz(profile.cpuMaxFreqMhz),
                    status = if (profile.cpuCores <= 2) DfStatus.WARN else DfStatus.OK,
                    progress = (profile.cpuCores / 8f).coerceIn(0.15f, 1f)
                )
            }
        }
        Spacer(Modifier.height(DfSpace.s3))
        Row(horizontalArrangement = Arrangement.spacedBy(DfSpace.s3)) {
            Box(Modifier.weight(1f)) {
                DfMetricCell(
                    label = "GPU",
                    value = profile.gpu.renderer,
                    status = if (profile.gpu.vulkanSupported) DfStatus.OK else DfStatus.NEUTRAL
                )
            }
            Box(Modifier.weight(1f)) {
                DfMetricCell(
                    label = "存储",
                    value = "${Format.decimal(storageGb, 1)} GB",
                    unit = "可用",
                    status = storageStatus,
                    progress = storageProgress
                )
            }
        }
        Spacer(Modifier.height(DfSpace.s3))
        Row(horizontalArrangement = Arrangement.spacedBy(DfSpace.s3)) {
            Box(Modifier.weight(1f)) {
                DfMetricCell(
                    label = "系统",
                    value = "API ${profile.sdkInt}",
                    unit = if (profile.is64Bit) "64 位" else "32 位",
                    status = if (profile.is64Bit) DfStatus.OK else DfStatus.DANGER
                )
            }
            Box(Modifier.weight(1f)) {
                DfMetricCell(
                    label = "芯片",
                    value = profile.soc
                )
            }
        }
    }
}

/**
 * 结论卡：全页唯一有色底的卡。
 * 配置区只留「模型规模 / 量化档位」两格；线程与上下文从首屏撤掉，
 * 压成跑分区一行小字，信息不丢但不占结论区。数据仍来自 recommendation.items。
 * 三档结论除了换色，还带一个状态点 + 文字标签，避免只靠颜色区分。
 */
@Composable
fun DfVerdictCard(
    recommendation: Recommendation,
    profile: DeviceProfile,
    benchmark: CpuBenchmarkResult
) {
    val colors = LocalDfColors.current
    val accent = when (recommendation.verdict) {
        Verdict.RUNNABLE -> colors.primary
        Verdict.MARGINAL -> colors.warn
        Verdict.NOT_RECOMMENDED -> colors.danger
    }
    val background = when (recommendation.verdict) {
        Verdict.RUNNABLE -> colors.primarySoft
        Verdict.MARGINAL -> colors.warnSoft
        Verdict.NOT_RECOMMENDED -> colors.dangerSoft
    }
    val border = when (recommendation.verdict) {
        Verdict.RUNNABLE -> colors.primaryLine
        else -> colors.line
    }
    val configItems = recommendation.items.filterNot {
        it.title.contains("线程") || it.title.contains("上下文")
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(DfRadius.sheet))
            .background(background)
            .border(1.dp, border, RoundedCornerShape(DfRadius.sheet))
            .padding(DfSpace.s5)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(accent)
            )
            Spacer(Modifier.width(6.dp))
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(DfRadius.pill))
                    .background(accent)
                    .padding(horizontal = 10.dp, vertical = 4.dp)
            ) {
                Text(text = recommendation.verdict.label, style = DfType.label, color = colors.primaryOn)
            }
            Spacer(Modifier.weight(1f))
            Text(text = "体检结论", style = DfType.micro, color = accent.copy(alpha = 0.7f))
        }

        Spacer(Modifier.height(DfSpace.s3))
        Text(text = recommendation.headline, style = DfType.h1, color = accent)

        Spacer(Modifier.height(DfSpace.s3))
        Column(verticalArrangement = Arrangement.spacedBy(DfSpace.s2)) {
            configItems.chunked(2).forEach { rowItems ->
                Row(horizontalArrangement = Arrangement.spacedBy(DfSpace.s2)) {
                    rowItems.forEach { item ->
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(DfRadius.inner))
                                .background(colors.surface.copy(alpha = 0.7f))
                                .padding(horizontal = 11.dp, vertical = 8.dp)
                        ) {
                            Text(
                                text = item.title,
                                style = DfType.micro,
                                color = accent.copy(alpha = 0.62f),
                                maxLines = 1
                            )
                            Spacer(Modifier.height(2.dp))
                            Text(
                                text = item.value,
                                style = DfType.number,
                                color = accent,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    if (rowItems.size == 1) {
                        Spacer(Modifier.weight(1f))
                    }
                }
            }
        }

        Spacer(Modifier.height(DfSpace.s3))
        Text(
            text = recommendation.summary,
            style = DfType.bodySm,
            color = accent.copy(alpha = 0.86f)
        )

        Spacer(Modifier.height(DfSpace.s3))
        Box(Modifier.fillMaxWidth().height(1.dp).background(accent.copy(alpha = 0.18f)))
        Spacer(Modifier.height(DfSpace.s2))
        Text(
            text = "依据：" + buildString {
                append("${profile.cpuCores} 核")
                append(" · ").append(Format.bytes(profile.availableRamBytes)).append(" 可用")
                append(" · ").append(Format.decimal(benchmark.gflops)).append(" GFLOPS")
            },
            style = DfType.micro,
            color = accent.copy(alpha = 0.78f)
        )
    }
}

/**
 * 建议行：默认一行依据，点开后是完整依据 + 一个动作出口。
 * 依据文案仍来自 RecommendationEngine，UI 只负责折叠与动作，不新增计算。
 */
@Composable
fun DfRecommendationRow(
    item: RecommendationItem,
    actionLabel: String,
    onAction: () -> Unit
) {
    val colors = LocalDfColors.current
    var expanded by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(DfRadius.card)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(colors.surface)
            .border(1.dp, colors.line, shape)
            .clickable { expanded = !expanded }
            .padding(horizontal = 14.dp, vertical = DfSpace.s3)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = item.title,
                modifier = Modifier.width(56.dp),
                style = DfType.label,
                color = colors.muted
            )
            Text(
                text = item.value,
                modifier = Modifier.weight(1f),
                style = DfType.number,
                color = colors.primary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = if (expanded) "收起" else "依据",
                style = DfType.micro,
                color = colors.muted
            )
        }
        Spacer(Modifier.height(DfSpace.s1))
        Text(
            text = item.reason,
            style = DfType.caption,
            color = colors.ink2,
            maxLines = if (expanded) Int.MAX_VALUE else 1,
            overflow = TextOverflow.Ellipsis
        )
        if (expanded) {
            Spacer(Modifier.height(DfSpace.s3))
            Box(Modifier.fillMaxWidth().height(1.dp).background(colors.line))
            Spacer(Modifier.height(DfSpace.s2))
            Text(
                text = "$actionLabel ›",
                style = DfType.label,
                color = colors.primary,
                modifier = Modifier
                    .clip(RoundedCornerShape(DfRadius.inner))
                    .clickable { onAction() }
                    .padding(vertical = DfSpace.s1)
            )
        }
    }
}

@Composable
fun DfButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    primary: Boolean = true,
    enabled: Boolean = true
) {
    val colors = LocalDfColors.current
    val shape = RoundedCornerShape(DfRadius.button)
    val background = when {
        !enabled -> colors.surfaceAlt
        primary -> colors.primary
        else -> colors.surface
    }
    val contentColor = when {
        !enabled -> colors.muted
        primary -> colors.primaryOn
        else -> colors.ink
    }
    Box(
        modifier = modifier
            .height(46.dp)
            .clip(shape)
            .background(background)
            .then(
                if (enabled && !primary) {
                    Modifier.border(1.dp, colors.line, shape)
                } else {
                    Modifier
                }
            )
            .clickable(enabled = enabled) { onClick() },
        contentAlignment = Alignment.Center
    ) {
        Text(text = text, style = DfType.h2, color = contentColor)
    }
}
