package com.devicefit.app.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import com.devicefit.app.BenchRound
import com.devicefit.app.Format
import com.devicefit.app.ui.theme.DfRadius
import com.devicefit.app.ui.theme.DfType
import com.devicefit.app.ui.theme.LocalDfColors

/**
 * 轻量图表：只画数据，不加网格、不加坐标轴、不做动画。
 * 点数固定（3 轮 / 4 段 / 5 个 RSS 采样），一次绘制即可，避免低端机掉帧。
 */

@Composable
fun RoundBarChart(rounds: List<BenchRound>, modifier: Modifier = Modifier) {
    val colors = LocalDfColors.current
    if (rounds.size < 2) {
        DfChartEmpty("跑满 2 轮以上后显示各轮生成速度", modifier)
        return
    }
    val maxValue = (rounds.maxOf { it.tgTokPerSec } * 1.15).coerceAtLeast(0.1)
    Column(modifier) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(80.dp)
        ) {
            val slot = size.width / rounds.size
            val barWidth = minOf(slot * 0.44f, 36.dp.toPx())
            val baseY = size.height - 1.dp.toPx()
            drawLine(
                color = colors.line,
                start = Offset(0f, baseY),
                end = Offset(size.width, baseY),
                strokeWidth = 1.dp.toPx()
            )
            rounds.forEachIndexed { index, round ->
                val ratio = (round.tgTokPerSec / maxValue).toFloat().coerceIn(0f, 1f)
                val barHeight = ratio * (size.height - 8.dp.toPx())
                drawRoundRect(
                    color = colors.primary,
                    topLeft = Offset(slot * index + (slot - barWidth) / 2f, baseY - barHeight),
                    size = Size(barWidth, barHeight),
                    cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx())
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        Row(modifier = Modifier.fillMaxWidth()) {
            rounds.forEach { round ->
                Column(
                    modifier = Modifier.weight(1f),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = Format.decimal(round.tgTokPerSec, 1),
                        style = DfType.micro,
                        color = colors.ink
                    )
                    Text(text = "R${round.index}", style = DfType.micro, color = colors.muted)
                }
            }
        }
    }
}

@Composable
fun ChunkLineChart(
    chunks: List<Double>,
    totalTokens: Int,
    modifier: Modifier = Modifier
) {
    val colors = LocalDfColors.current
    if (chunks.size < 2) {
        DfChartEmpty("长序列测试完成后显示分段速度", modifier)
        return
    }
    val minValue = chunks.minOrNull() ?: 0.0
    val maxValue = chunks.maxOrNull() ?: 0.0
    val span = (maxValue - minValue).coerceAtLeast(0.1)
    Column(modifier) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(72.dp)
        ) {
            val inset = 4.dp.toPx()
            val top = 8.dp.toPx()
            val bottom = size.height - 8.dp.toPx()
            val usableWidth = size.width - inset * 2
            val stepX = usableWidth / (chunks.size - 1)
            val path = Path()
            chunks.indices.forEach { index ->
                val ratio = ((chunks[index] - minValue) / span).toFloat()
                val x = inset + stepX * index
                val y = bottom - ratio * (bottom - top)
                if (index == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            drawLine(
                color = colors.line,
                start = Offset(0f, bottom + 1.dp.toPx()),
                end = Offset(size.width, bottom + 1.dp.toPx()),
                strokeWidth = 1.dp.toPx()
            )
            drawPath(
                path = path,
                color = colors.primary,
                style = Stroke(
                    width = (if (colors.dark) 2.dp else 1.6.dp).toPx(),
                    cap = StrokeCap.Round,
                    join = StrokeJoin.Round
                )
            )
            chunks.indices.forEach { index ->
                val ratio = ((chunks[index] - minValue) / span).toFloat()
                drawCircle(
                    color = colors.primary,
                    radius = (if (colors.dark) 3.5.dp else 3.dp).toPx(),
                    center = Offset(inset + stepX * index, bottom - ratio * (bottom - top))
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(text = "0", style = DfType.micro, color = colors.muted)
            Text(text = "$totalTokens token", style = DfType.micro, color = colors.muted)
        }
    }
}

@Composable
fun RssAreaChart(samples: List<Double?>, modifier: Modifier = Modifier) {
    val colors = LocalDfColors.current
    val values = samples.filterNotNull()
    if (values.size < 2) {
        DfChartEmpty("本次运行未采集到进程内存采样", modifier)
        return
    }
    val minValue = values.minOrNull() ?: 0.0
    val maxValue = values.maxOrNull() ?: 0.0
    val span = (maxValue - minValue).coerceAtLeast(1.0)
    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(46.dp)
    ) {
        val inset = 4.dp.toPx()
        val usableWidth = size.width - inset * 2
        val stepX = usableWidth / (values.size - 1)
        val top = 6.dp.toPx()
        val bottom = size.height - 2.dp.toPx()
        val line = Path()
        values.indices.forEach { index ->
            val ratio = ((values[index] - minValue) / span).toFloat()
            val x = inset + stepX * index
            val y = bottom - ratio * (bottom - top)
            if (index == 0) line.moveTo(x, y) else line.lineTo(x, y)
        }
        val area = Path().apply {
            addPath(line)
            lineTo(inset + usableWidth, bottom)
            lineTo(inset, bottom)
            close()
        }
        drawPath(path = area, color = colors.primary.copy(alpha = if (colors.dark) 0.18f else 0.14f))
        drawPath(
            path = line,
            color = colors.primary.copy(alpha = if (colors.dark) 0.8f else 0.6f),
            style = Stroke(width = (if (colors.dark) 2.dp else 1.2.dp).toPx())
        )
    }
}

/** 图表空态：虚线框 + 一句说明，替代"直接不显示"造成的布局跳动。 */
@Composable
fun DfChartEmpty(message: String, modifier: Modifier = Modifier) {
    val colors = LocalDfColors.current
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(64.dp)
            .drawBehind {
                drawRoundRect(
                    color = colors.lineStrong,
                    style = Stroke(
                        width = 1.dp.toPx(),
                        pathEffect = PathEffect.dashPathEffect(
                            intervals = floatArrayOf(6.dp.toPx(), 4.dp.toPx())
                        )
                    ),
                    cornerRadius = CornerRadius(DfRadius.card.toPx())
                )
            },
        contentAlignment = Alignment.Center
    ) {
        Text(text = message, style = DfType.caption, color = colors.muted)
    }
}
