package com.devicefit.app

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import androidx.core.content.FileProvider
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 把体检结果画成一张 1080 宽的长图，保存到应用缓存目录并通过系统分享面板导出。
 * 不依赖任何第三方库，也不需要存储权限。
 */
object ReportExporter {

    private const val WIDTH = 1080
    private const val PAD = 56
    private const val MAX_HEIGHT = 4200

    private const val BG = 0xFFF5F6F8.toInt()
    private const val CARD = Color.WHITE
    private const val INK = 0xFF111827.toInt()
    private const val MUTED = 0xFF6B7280.toInt()
    private const val LINE = 0xFFE5E7EB.toInt()
    private const val TEAL = 0xFF0F766E.toInt()
    private const val TEAL_SOFT = 0xFFE6F7F4.toInt()

    fun render(
        profile: DeviceProfile,
        benchmark: CpuBenchmarkResult,
        recommendation: Recommendation,
        model: GgufModelInfo?,
        bench: LlamaBenchResult?,
        longRun: LongRunResult?
    ): Bitmap {
        val bitmap = Bitmap.createBitmap(WIDTH, MAX_HEIGHT, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(BG)
        val sheet = Sheet(canvas)

        // 顶部品牌区
        val logo = RectF(PAD.toFloat(), 56f, PAD + 92f, 148f)
        val logoPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = TEAL }
        canvas.drawRoundRect(logo, 22f, 22f, logoPaint)
        sheet.text("DF", PAD + 46f, 112f, 38f, Color.WHITE, bold = true, center = true)
        sheet.text("DeviceFit", PAD + 116f, 96f, 42f, INK, bold = true)
        sheet.text("端侧大模型设备体检", PAD + 116f, 134f, 25f, MUTED)
        sheet.text("v${BuildConfig.VERSION_NAME}", WIDTH - PAD.toFloat(), 96f, 25f, MUTED, alignRight = true)

        sheet.y = 190f
        sheet.text(
            "${profile.manufacturer} ${profile.model} · Android ${profile.androidRelease}" +
                " (API ${profile.sdkInt})",
            PAD.toFloat(), sheet.y, 30f, INK, bold = true
        )
        sheet.y += 36f
        sheet.text(
            "报告时间 " + formatTime(profile.checkedAt),
            PAD.toFloat(), sheet.y, 24f, MUTED
        )
        sheet.y += 40f

        // 结论卡
        sheet.card {
            val pillText = recommendation.verdict.label
            val pillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = TEAL_SOFT }
            val pillWidth = 42f + pillText.length * 24f
            canvas.drawRoundRect(
                RectF(PAD + 32f, sheet.y, PAD + 32f + pillWidth, sheet.y + 52f),
                26f, 26f, pillPaint
            )
            sheet.text(pillText, PAD + 32f + pillWidth / 2f, sheet.y + 35f, 25f, TEAL,
                bold = true, center = true)
            sheet.y += 76f
            sheet.wrapped(recommendation.headline, PAD + 32f, sheet.y, WIDTH - PAD * 2 - 64f,
                38f, INK, bold = true, lineGap = 14f)
            sheet.y += 8f
            sheet.wrapped(recommendation.summary, PAD + 32f, sheet.y, WIDTH - PAD * 2 - 64f,
                25f, MUTED, lineGap = 12f)
            sheet.y += 18f
            val core = recommendation.items.joinToString(" · ") { it.value }
            sheet.wrapped(core, PAD + 32f, sheet.y, WIDTH - PAD * 2 - 64f, 30f, TEAL,
                bold = true, lineGap = 10f)
        }

        // 体检结果
        sheet.section("体检结果")
        sheet.card {
            deviceRow(sheet, "内存", "${Format.bytes(profile.totalRamBytes)} 总 / " +
                "${Format.bytes(profile.availableRamBytes)} 可用")
            deviceRow(sheet, "处理器", "${profile.cpuCores} 核 · 最高 " +
                Format.mhz(profile.cpuMaxFreqMhz) + " · " + profile.cpuClusterLabel)
            deviceRow(sheet, "GPU", profile.gpu.renderer + " · GLES " + profile.gpu.glesVersion)
            deviceRow(sheet, "存储", "${Format.bytes(profile.storageAvailableBytes)} 可用 / " +
                "${Format.bytes(profile.storageTotalBytes)} 总")
            deviceRow(sheet, "系统", profile.abis.joinToString(" / "))
            deviceRow(sheet, "芯片", profile.soc, last = true)
        }

        // CPU 算力
        sheet.section("CPU 算力")
        sheet.card {
            sheet.text(Format.decimal(benchmark.gflops), PAD + 32f, sheet.y, 58f, TEAL, bold = true)
            val numWidth = 32f + Format.decimal(benchmark.gflops).length * 34f
            sheet.text("GFLOPS · 多线程浮点", PAD + 32f + numWidth, sheet.y - 4f, 24f, MUTED)
            sheet.y += 48f
            sheet.wrapped(
                "${benchmark.tier.label}档 · ${benchmark.threads} 线程 · " +
                    "单线程 ${Format.decimal(benchmark.singleGflops)} GFLOPS · " +
                    "并行扩展 ${Format.decimal(benchmark.scaling, 1)}×",
                PAD + 32f, sheet.y, WIDTH - PAD * 2 - 64f, 25f, MUTED, lineGap = 10f
            )
        }

        // 建议配置
        sheet.section("建议配置")
        sheet.card {
            recommendation.items.forEachIndexed { index, item ->
                sheet.text(item.title, PAD + 32f, sheet.y, 24f, MUTED)
                sheet.text(item.value, PAD + 152f, sheet.y, 29f, INK, bold = true)
                sheet.y += 32f
                sheet.wrapped(item.reason, PAD + 152f, sheet.y, WIDTH - PAD * 2 - 184f,
                    23f, MUTED, lineGap = 8f)
                if (index != recommendation.items.lastIndex) {
                    sheet.divider()
                }
            }
        }

        if (model != null) {
            sheet.section("模型文件")
            sheet.card {
                deviceRow(sheet, "名称", model.modelName ?: model.fileName)
                deviceRow(sheet, "参数", "${Format.params(model.parameterCount)} · " +
                    model.quantLabel + " · 权重 ${Format.bytes(model.weightBytes)}")
                deviceRow(sheet, "结构", "${model.blockCount} 层 · ${model.headCount} 头 · " +
                    "KV 头 ${model.headCountKv} · 原生上下文 ${model.trainedContext}",
                    last = true)
            }
        }

        if (bench != null) {
            sheet.section("真机跑分 · ${bench.rounds.size} 轮")
            sheet.card {
                deviceRow(sheet, "生成速度", "${Format.decimal(bench.tgTokPerSec, 1)} token/s · " +
                    "${bench.threads} 线程 · 纯 CPU")
                deviceRow(sheet, "处理速度", "${Format.decimal(bench.ppTokPerSec, 1)} token/s · " +
                    "prompt ${bench.ppTokens} token"
                        + " · 波动 ±${Format.decimal(bench.ppStd, 1)}")
                deviceRow(sheet, "首 token", "${Format.decimal(bench.ttftMs, 0)} ms · " +
                    "波动 ±${Format.decimal(bench.ttftStd, 0)} ms")
                deviceRow(sheet, "加载耗时", "${Format.decimal(bench.loadMs / 1000.0, 2)} s")
                deviceRow(sheet, "内存驻留", bench.rssPeakMb?.let {
                    "峰值 ${Format.decimal(it, 0)} MB" +
                        (bench.rssDeltaMb?.let { d ->
                            " · 增量 ${if (d >= 0) "+" else ""}${Format.decimal(d, 0)} MB"
                        } ?: "")
                } ?: "系统未暴露进程 RSS", last = true)
            }
        }

        if (longRun != null) {
            sheet.section("长序列压力测试 · ${longRun.ctxSize} 上下文")
            sheet.card {
                deviceRow(sheet, "生成速度", "${Format.decimal(longRun.tgTokPerSec, 1)} token/s · " +
                    "连续 ${longRun.genTokens} token")
                deviceRow(sheet, "分段速度", longRun.chunkTps.joinToString(" / ") {
                    Format.decimal(it, 1)
                } + (longRun.chunkDropPct?.let { d ->
                    "（${if (d >= 0) "降" else "升"} ${Format.decimal(kotlin.math.abs(d), 1)}%）"
                } ?: ""))
                deviceRow(sheet, "内存走势", longRun.rssPeakMb?.let { peak ->
                    "峰值 ${Format.decimal(peak, 0)} MB" +
                        (longRun.rssDeltaMb?.let { d ->
                            " · 增量 ${if (d >= 0) "+" else ""}${Format.decimal(d, 0)} MB"
                        } ?: "")
                } ?: "系统未暴露进程 RSS", last = true)
            }
        }

        sheet.y += 8f
        sheet.text(
            "由 DeviceFit v${BuildConfig.VERSION_NAME} 在本机生成 · 无网络、无上传",
            WIDTH / 2f, sheet.y, 22f, MUTED, center = true
        )
        sheet.y += 40f

        val height = sheet.y.toInt().coerceAtMost(MAX_HEIGHT)
        return Bitmap.createBitmap(bitmap, 0, 0, WIDTH, height)
    }

    /** 保存到缓存目录，返回文件。 */
    fun save(context: Context, bitmap: Bitmap): File {
        val dir = File(context.cacheDir, "reports")
        if (!dir.exists() && !dir.mkdirs()) {
            throw IllegalStateException("无法创建报告目录")
        }
        val name = "devicefit-report-" +
            SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date()) + ".png"
        val file = File(dir, name)
        FileOutputStream(file).use { output ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, output)
        }
        return file
    }

    /** 通过系统分享面板导出图片。 */
    fun share(context: Context, file: File) {
        val uri = FileProvider.getUriForFile(
            context, "${context.packageName}.fileprovider", file
        )
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "image/png"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, "分享体检报告"))
    }

    private fun deviceRow(sheet: Sheet, label: String, value: String, last: Boolean = false) {
        sheet.text(label, PAD + 32f, sheet.y, 24f, MUTED)
        sheet.wrapped(value, PAD + 152f, sheet.y, WIDTH - PAD * 2 - 184f, 27f, INK, lineGap = 8f)
        if (!last) {
            sheet.divider()
        }
    }

    private fun formatTime(millis: Long): String =
        SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.CHINA).format(Date(millis))

    /** 简易绘制游标：维护当前 y，按需画文字、卡片与分隔线。 */
    private class Sheet(private val canvas: Canvas) {

        var y: Float = 0f

        private var dryRun = false

        private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val cardPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = CARD }
        private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = LINE
            strokeWidth = 2f
        }

        fun section(title: String) {
            y += 34f
            text(title, PAD.toFloat(), y, 30f, INK, bold = true)
            y += 18f
        }

        /** 先空跑一遍量出内容高度，铺好白色卡片背景，再真正绘制一遍。 */
        fun card(block: () -> Unit) {
            y += 14f
            val top = y
            val innerTop = y + 30f
            y = innerTop
            dryRun = true
            block()
            val contentBottom = y
            dryRun = false
            val bottom = contentBottom + 26f
            cardPaint.color = CARD
            canvas.drawRoundRect(
                RectF(PAD.toFloat(), top, (WIDTH - PAD).toFloat(), bottom),
                28f, 28f, cardPaint
            )
            y = innerTop
            block()
            y = bottom
        }

        fun text(
            value: String,
            x: Float,
            baseline: Float,
            size: Float,
            color: Int,
            bold: Boolean = false,
            center: Boolean = false,
            alignRight: Boolean = false
        ) {
            if (dryRun) return
            textPaint.color = color
            textPaint.textSize = size
            textPaint.typeface = if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
            val dx = when {
                center -> -textPaint.measureText(value) / 2f
                alignRight -> -textPaint.measureText(value)
                else -> 0f
            }
            canvas.drawText(value, x + dx, baseline, textPaint)
        }

        fun wrapped(
            value: String,
            x: Float,
            baseline: Float,
            maxWidth: Float,
            size: Float,
            color: Int,
            bold: Boolean = false,
            lineGap: Float = 10f
        ) {
            textPaint.color = color
            textPaint.textSize = size
            textPaint.typeface = if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT

            var lineY = baseline
            val lineHeight = size + lineGap
            val builder = StringBuilder()
            for (ch in value) {
                if (ch == '\n') {
                    if (!dryRun) canvas.drawText(builder.toString(), x, lineY, textPaint)
                    builder.clear()
                    lineY += lineHeight
                    continue
                }
                builder.append(ch)
                if (textPaint.measureText(builder.toString()) > maxWidth) {
                    builder.deleteCharAt(builder.length - 1)
                    if (!dryRun) canvas.drawText(builder.toString(), x, lineY, textPaint)
                    builder.clear()
                    builder.append(ch)
                    lineY += lineHeight
                }
            }
            if (builder.isNotEmpty() && !dryRun) {
                canvas.drawText(builder.toString(), x, lineY, textPaint)
            }
            y = lineY + lineHeight - lineGap
        }

        fun divider() {
            y += 20f
            if (!dryRun) {
                canvas.drawLine(PAD + 32f, y, (WIDTH - PAD - 32).toFloat(), y, linePaint)
            }
            y += 26f
        }
    }
}
