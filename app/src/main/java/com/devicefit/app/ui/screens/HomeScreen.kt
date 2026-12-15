package com.devicefit.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.devicefit.app.CpuBenchmarkResult
import com.devicefit.app.DeviceProfile
import com.devicefit.app.Format
import com.devicefit.app.GgufModelInfo
import com.devicefit.app.LlamaBenchResult
import com.devicefit.app.LongRunResult
import com.devicefit.app.Recommendation
import com.devicefit.app.RecommendationItem
import com.devicefit.app.ui.components.ChunkLineChart
import com.devicefit.app.ui.components.DfButton
import com.devicefit.app.ui.components.DfCard
import com.devicefit.app.ui.components.DfMetricGrid
import com.devicefit.app.ui.components.DfRecommendationRow
import com.devicefit.app.ui.components.DfSectionHeader
import com.devicefit.app.ui.components.DfVerdictCard
import com.devicefit.app.ui.components.RoundBarChart
import com.devicefit.app.ui.components.RssAreaChart
import com.devicefit.app.ui.theme.DfRadius
import com.devicefit.app.ui.theme.DfSpace
import com.devicefit.app.ui.theme.DfType
import com.devicefit.app.ui.theme.LocalDfColors
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs

/**
 * P0 首页（方向 B「临床报告」）。
 *
 * 只读展示：结论卡 / 指标网格 / 建议行 / 跑分摘要 / 更多入口。
 * 所有动作（选模型、重新体检、跑分详情、导出）都通过回调交给 MainScreen 接线，
 * 不改 DeviceFitViewModel，也不新增 UiState 字段。
 */
@Composable
fun HomeScreen(
    profile: DeviceProfile,
    benchmark: CpuBenchmarkResult,
    recommendation: Recommendation,
    model: GgufModelInfo?,
    bench: LlamaBenchResult?,
    longRun: LongRunResult?,
    onRerun: () -> Unit,
    onPickModel: () -> Unit,
    onOpenBench: () -> Unit,
    onOpenLegacy: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LocalDfColors.current
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(colors.bg)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = DfSpace.gutter)
            .padding(top = DfSpace.s4, bottom = DfSpace.s7)
    ) {
        HomeTopBar(onRerun = onRerun)

        Spacer(Modifier.height(DfSpace.s3))
        Text(
            text = "${profile.manufacturer} ${profile.model}",
            style = DfType.h2.copy(fontSize = 16.sp, fontWeight = FontWeight.Bold),
            color = colors.ink
        )
        Spacer(Modifier.height(2.dp))
        Text(
            text = buildString {
                append(formatReportTime(profile.checkedAt))
                append(" · Android ").append(profile.androidRelease)
                if (model != null) {
                    append(" · ").append(Format.params(model.parameterCount))
                    append(" · ").append(model.quantLabel)
                    quantBitNote(model.quantLabel)?.let { append("（").append(it).append("）") }
                }
            },
            style = DfType.caption,
            color = colors.muted
        )

        Spacer(Modifier.height(DfSpace.s4))
        DfVerdictCard(
            recommendation = recommendation,
            profile = profile,
            benchmark = benchmark
        )

        DfSectionHeader(title = "关键指标", trailing = "6 项")
        DfMetricGrid(profile = profile, benchmark = benchmark)

        DfSectionHeader(title = "建议配置", trailing = "4 条")
        recommendation.items.forEachIndexed { index, item ->
            DfRecommendationRow(
                item = item,
                actionLabel = recommendationActionLabel(item.title, model != null),
                onAction = {
                    if (item.title.startsWith("模型") || item.title.startsWith("量化")) {
                        onPickModel()
                    } else {
                        onOpenBench()
                    }
                }
            )
            if (index != recommendation.items.lastIndex) {
                Spacer(Modifier.height(DfSpace.s3))
            }
        }

        DfSectionHeader(
            title = "跑分摘要",
            trailing = if (bench != null) "详情 ›" else null,
            onTrailingClick = if (bench != null) onOpenBench else null
        )
        BenchSummary(
            bench = bench,
            longRun = longRun,
            model = model,
            configHint = if (bench != null) benchConfigLine(recommendation.items) else null,
            onPickModel = onPickModel,
            onOpenBench = onOpenBench
        )

        DfSectionHeader(title = "更多")
        DfCard {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onOpenLegacy() }
                    .padding(DfSpace.s4),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "模型文件 · 长序列 · 历史 · 导出",
                        style = DfType.h2,
                        color = colors.ink
                    )
                    Spacer(Modifier.height(3.dp))
                    Text(
                        text = "这些操作在完整报告页完成",
                        style = DfType.caption,
                        color = colors.muted
                    )
                }
                Text(text = "›", style = DfType.h1, color = colors.primary)
            }
        }

        Spacer(Modifier.height(DfSpace.s6))
        Text(
            text = "DeviceFit v0.8 · llama.cpp CPU · 无网络、无上传",
            modifier = Modifier.fillMaxWidth(),
            style = DfType.micro,
            color = colors.muted
        )
    }
}

@Composable
private fun HomeTopBar(onRerun: () -> Unit) {
    val colors = LocalDfColors.current
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .size(24.dp)
                .clip(RoundedCornerShape(7.dp))
                .background(colors.primary),
            contentAlignment = Alignment.Center
        ) {
            Text(text = "DF", style = DfType.micro, color = colors.primaryOn)
        }
        Spacer(Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(text = "DeviceFit", style = DfType.h2, color = colors.ink)
            Text(text = "端侧大模型设备体检", style = DfType.micro, color = colors.muted)
        }
        Text(
            text = "重新体检",
            style = DfType.label,
            color = colors.primary,
            modifier = Modifier
                .clip(RoundedCornerShape(DfRadius.inner))
                .clickable { onRerun() }
                .padding(horizontal = DfSpace.s2, vertical = DfSpace.s1)
        )
    }
}

/**
 * 跑分摘要：有数据时给 KPI + 三张图，没有数据时给一句说明 + 一个出口。
 * 图表数据全部来自现有 LlamaBenchResult / LongRunResult，不新增字段。
 */
@Composable
private fun BenchSummary(
    bench: LlamaBenchResult?,
    longRun: LongRunResult?,
    model: GgufModelInfo?,
    configHint: String?,
    onPickModel: () -> Unit,
    onOpenBench: () -> Unit
) {
    val colors = LocalDfColors.current

    if (bench == null && longRun == null) {
        DfCard {
            Column(modifier = Modifier.padding(DfSpace.s4)) {
                Text(
                    text = "还没有真机跑分",
                    style = DfType.h2,
                    color = colors.ink
                )
                Spacer(Modifier.height(DfSpace.s1))
                Text(
                    text = if (model == null) {
                        "先选一个 .gguf 模型，跑分会真实加载并计时。"
                    } else {
                        "模型已就绪，短跑分约 5–8 秒，期间 CPU 满载。"
                    },
                    style = DfType.caption,
                    color = colors.ink2
                )
                Spacer(Modifier.height(DfSpace.s3))
                DfButton(
                    text = if (model == null) "选择 GGUF 模型" else "打开跑分页",
                    onClick = if (model == null) onPickModel else onOpenBench
                )
            }
        }
        return
    }

    DfCard {
        Column(modifier = Modifier.padding(DfSpace.s4)) {
            if (bench != null) {
                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    KpiColumn(
                        value = Format.decimal(bench.tgTokPerSec, 1),
                        unit = "tok/s",
                        label = "生成",
                        accent = true,
                        modifier = Modifier.weight(1f)
                    )
                    KpiDivider()
                    KpiColumn(
                        value = Format.decimal(bench.ppTokPerSec, 1),
                        unit = "tok/s",
                        label = "处理",
                        accent = false,
                        modifier = Modifier.weight(1f)
                    )
                    KpiDivider()
                    KpiColumn(
                        value = Format.decimal(bench.ttftMs, 0),
                        unit = "ms",
                        label = "首 token",
                        accent = false,
                        modifier = Modifier.weight(1f)
                    )
                }

                if (configHint != null) {
                    Spacer(Modifier.height(DfSpace.s2))
                    Text(
                        text = configHint,
                        modifier = Modifier.fillMaxWidth(),
                        textAlign = TextAlign.End,
                        style = DfType.micro,
                        color = colors.muted
                    )
                }

                Spacer(Modifier.height(DfSpace.s4))
                ChartCaption(
                    title = "各轮生成速度",
                    value = "波动 ±" + Format.decimal(bench.tgStd, 1)
                )
                Spacer(Modifier.height(DfSpace.s2))
                RoundBarChart(rounds = bench.rounds)
            }

            if (longRun != null) {
                if (bench != null) {
                    Spacer(Modifier.height(DfSpace.s4))
                    Box(Modifier.fillMaxWidth().height(1.dp).background(colors.line))
                    Spacer(Modifier.height(DfSpace.s3))
                }
                ChartCaption(
                    title = "长序列 · ${longRun.ctxSize} 上下文",
                    value = longRun.chunkDropPct?.let { drop ->
                        (if (drop >= 0) "末段降 " else "末段升 ") + Format.decimal(abs(drop), 1) + "%"
                    },
                    warn = (longRun.chunkDropPct ?: 0.0) >= 5.0
                )
                Spacer(Modifier.height(DfSpace.s2))
                ChunkLineChart(
                    chunks = longRun.chunkTps,
                    totalTokens = longRun.genTokens
                )
                Spacer(Modifier.height(DfSpace.s2))
                RssAreaChart(samples = longRun.rssSamplesMb)
                val start = longRun.rssStartMb
                val end = longRun.rssEndMb
                if (start != null && end != null) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "内存 ${Format.decimal(start, 0)} → ${Format.decimal(end, 0)} MB（" +
                            (if (end - start >= 0) "+" else "") +
                            Format.decimal(end - start, 0) + " MB）",
                        style = DfType.micro,
                        color = colors.muted
                    )
                }
            }
        }
    }
}

@Composable
private fun KpiColumn(
    value: String,
    unit: String,
    label: String,
    accent: Boolean,
    modifier: Modifier = Modifier
) {
    val colors = LocalDfColors.current
    Column(modifier = modifier) {
        Text(
            text = value,
            style = if (accent) DfType.numberLarge else DfType.number.copy(fontSize = 19.sp),
            color = if (accent) colors.primary else colors.ink,
            maxLines = 1
        )
        Text(text = unit.uppercase(Locale.US), style = DfType.micro, color = colors.muted)
        Spacer(Modifier.height(3.dp))
        Text(text = label, style = DfType.micro, color = colors.muted)
    }
}

@Composable
private fun KpiDivider() {
    val colors = LocalDfColors.current
    Box(
        modifier = Modifier
            .width(1.dp)
            .height(42.dp)
            .background(colors.line)
    )
}

@Composable
private fun ChartCaption(title: String, value: String?, warn: Boolean = false) {
    val colors = LocalDfColors.current
    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = title,
            modifier = Modifier.weight(1f),
            style = DfType.label,
            color = colors.ink2
        )
        if (value != null) {
            Text(
                text = value,
                style = DfType.micro,
                color = if (warn) colors.warn else colors.muted
            )
        }
    }
}

private fun recommendationActionLabel(title: String, hasModel: Boolean): String = when {
    title.startsWith("模型") || title.startsWith("量化") ->
        if (hasModel) "换一个模型实测" else "选择模型实测"
    else -> "打开跑分页验证"
}

private fun formatReportTime(millis: Long): String =
    SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()).format(Date(millis))

/** Q5_K_M → "5-bit 量化"；F16 这类非 Q 量化不加注，避免写错。 */
private fun quantBitNote(label: String): String? {
    if (!label.startsWith("Q")) return null
    val bits = label.getOrNull(1)?.takeIf { it.isDigit() } ?: return null
    return "$bits-bit 量化"
}

/**
 * 首屏撤掉线程与上下文后，把这两项压成跑分区一行小字，例如 "4 线程 · 32K 上下文"。
 * 数值仍取自 recommendation.items，不新增字段。
 */
private fun benchConfigLine(items: List<RecommendationItem>): String? {
    val threads = items.firstOrNull { it.title == "推理线程" }?.value
    val context = items.firstOrNull { it.title == "上下文长度" }?.value?.let { raw ->
        val value = raw.takeWhile { it.isDigit() }.toIntOrNull()
        if (value != null && value >= 1024) "${value / 1024}K 上下文" else raw
    }
    return listOfNotNull(threads, context).takeIf { it.isNotEmpty() }?.joinToString(" · ")
}
