package com.devicefit.app

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.devicefit.app.ui.screens.HomeScreen
import com.devicefit.app.ui.screens.ModelRunConfig
import com.devicefit.app.ui.screens.ModelRunConfigSaver
import com.devicefit.app.ui.screens.ModelSettingsScreen
import com.devicefit.app.ui.theme.Canvas
import com.devicefit.app.ui.theme.Ink
import com.devicefit.app.ui.theme.Line
import com.devicefit.app.ui.theme.Muted
import com.devicefit.app.ui.theme.Teal
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun DeviceFitApp(viewModel: DeviceFitViewModel = viewModel()) {
    val state = viewModel.state
    val modelPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) viewModel.loadModel(uri)
    }
    Surface(modifier = Modifier.fillMaxSize(), color = Canvas) {
        val profile = state.profile
        val benchmark = state.benchmark
        val recommendation = state.recommendation
        when {
            state.phase == Phase.ERROR -> ErrorScreen(
                message = state.error ?: "未知错误",
                onRetry = viewModel::runCheck
            )
            state.phase == Phase.DONE && profile != null && benchmark != null && recommendation != null -> {
                // P0：默认走新首页；旧长页 ResultScreen 原样保留，随时可回退。
                var showLegacy by rememberSaveable { mutableStateOf(false) }
                // 06b：模型与参数页。选择只存在本层 UI state，尚未接进 ViewModel。
                var showSettings by rememberSaveable { mutableStateOf(false) }
                val recommendedConfig = remember(recommendation, state.model) {
                    val engineThreads = recommendation.items
                        .firstOrNull { it.title == "推理线程" }
                        ?.value?.takeWhile { it.isDigit() }?.toIntOrNull() ?: 4
                    val maxCtx = state.model?.let { RecommendationEngine.maxContext(profile, it) } ?: 0
                    ModelRunConfig(
                        threads = engineThreads,
                        context = if (maxCtx in 1..2047) maxCtx else 2048
                    )
                }
                var runConfig by rememberSaveable(stateSaver = ModelRunConfigSaver) {
                    mutableStateOf(recommendedConfig)
                }
                val maxContextTokens = state.model
                    ?.let { RecommendationEngine.maxContext(profile, it) } ?: 0
                when {
                    showSettings -> ModelSettingsScreen(
                        model = state.model,
                        availableRamBytes = profile.availableRamBytes,
                        cpuCores = profile.cpuCores,
                        maxContextTokens = maxContextTokens,
                        recommended = recommendedConfig,
                        initial = runConfig,
                        onPickModel = { modelPicker.launch(arrayOf("*/*")) },
                        onBack = { showSettings = false },
                        onSave = { config ->
                            runConfig = config
                            showSettings = false
                        }
                    )
                    showLegacy -> ResultScreen(
                        profile = profile,
                        benchmark = benchmark,
                        recommendation = recommendation,
                        model = state.model,
                        modelError = state.modelError,
                        modelPath = state.modelPath,
                        copying = state.copying,
                        copyProgress = state.copyProgress,
                        benchRunning = state.benchRunning,
                        bench = state.bench,
                        benchError = state.benchError,
                        longRunning = state.longRunning,
                        longRun = state.longRun,
                        longError = state.longError,
                        history = state.history,
                        onRerun = viewModel::runCheck,
                        onPickModel = { modelPicker.launch(arrayOf("*/*")) },
                        onRunBenchmark = viewModel::runBenchmark,
                        onRunLongBenchmark = viewModel::runLongBenchmark
                    )
                    else -> HomeScreen(
                        profile = profile,
                        benchmark = benchmark,
                        recommendation = recommendation,
                        model = state.model,
                        bench = state.bench,
                        longRun = state.longRun,
                        onRerun = viewModel::runCheck,
                        onPickModel = { modelPicker.launch(arrayOf("*/*")) },
                        onOpenBench = { showLegacy = true },
                        onOpenSettings = { showSettings = true },
                        onOpenLegacy = { showLegacy = true }
                    )
                }
            }
            else -> LoadingScreen(state)
        }
    }
}

@Composable
private fun LoadingScreen(state: UiState) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        LogoBox(56.dp)
        Spacer(Modifier.height(18.dp))
        Text("DeviceFit", fontSize = 24.sp, fontWeight = FontWeight.Bold, color = Ink)
        Text("端侧大模型设备体检", fontSize = 13.sp, color = Muted)
        Spacer(Modifier.height(30.dp))
        CircularProgressIndicator(color = Teal, strokeWidth = 3.dp)
        Spacer(Modifier.height(18.dp))
        Text(
            text = if (state.phase == Phase.BENCHMARKING) {
                "正在运行多线程浮点基准…"
            } else {
                "正在读取硬件信息…"
            },
            fontSize = 14.sp,
            fontWeight = FontWeight.Medium,
            color = Ink
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = "约 1–3 秒；基准测试会短暂占满 CPU",
            fontSize = 11.5.sp,
            color = Muted,
            textAlign = TextAlign.Center
        )
        val profile = state.profile
        if (profile != null) {
            Spacer(Modifier.height(18.dp))
            Text(
                text = "已识别 ${profile.manufacturer} ${profile.model}",
                fontSize = 11.5.sp,
                color = Muted,
                textAlign = TextAlign.Center
            )
        }
    }
}

@Composable
private fun ErrorScreen(message: String, onRetry: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(28.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        LogoBox(52.dp)
        Spacer(Modifier.height(18.dp))
        Text("体检没有完成", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = Ink)
        Spacer(Modifier.height(8.dp))
        Text(
            text = message,
            fontSize = 12.5.sp,
            color = Muted,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(24.dp))
        Button(
            onClick = onRetry,
            shape = RoundedCornerShape(12.dp),
            colors = ButtonDefaults.buttonColors(containerColor = Teal)
        ) {
            Text("再试一次", fontSize = 14.sp, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun ResultScreen(
    profile: DeviceProfile,
    benchmark: CpuBenchmarkResult,
    recommendation: Recommendation,
    model: GgufModelInfo?,
    modelError: String?,
    modelPath: String?,
    copying: Boolean,
    copyProgress: Float?,
    benchRunning: Boolean,
    bench: LlamaBenchResult?,
    benchError: String?,
    longRunning: Boolean,
    longRun: LongRunResult?,
    longError: String?,
    history: List<BenchmarkRecord>,
    onRerun: () -> Unit,
    onPickModel: () -> Unit,
    onRunBenchmark: () -> Unit,
    onRunLongBenchmark: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var exporting by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp)
            .padding(top = 18.dp, bottom = 32.dp)
    ) {
        Header(profile)
        Spacer(Modifier.height(16.dp))
        VerdictCard(recommendation)

        SectionTitle("体检结果")
        Panel {
            MetricRow(
                label = "内存",
                value = "${Format.bytes(profile.totalRamBytes)} 总 / " +
                    "${Format.bytes(profile.availableRamBytes)} 可用",
                detail = if (profile.isLowRamDevice) {
                    "系统标记为低内存设备（low-RAM）"
                } else {
                    "系统未标记为低内存设备"
                }
            )
            MetricRow(
                label = "处理器",
                value = "${profile.cpuCores} 核可用 · 最高 ${Format.mhz(profile.cpuMaxFreqMhz)}",
                detail = "${profile.cpuClusterLabel}｜${profile.cpuPhysicalCores} 个物理核"
            )
            MetricRow(
                label = "GPU",
                value = profile.gpu.renderer,
                detail = "${vulkanLabel(profile.gpu)}｜GLES ${profile.gpu.glesVersion}"
            )
            MetricRow(
                label = "存储",
                value = "${Format.bytes(profile.storageAvailableBytes)} 可用 / " +
                    "${Format.bytes(profile.storageTotalBytes)} 总",
                detail = "应用数据分区（/data）"
            )
            MetricRow(
                label = "系统",
                value = "Android ${profile.androidRelease} · API ${profile.sdkInt}",
                detail = profile.abis.joinToString(" / ") +
                    "｜" + if (profile.is64Bit) "64 位" else "仅 32 位"
            )
            MetricRow(
                label = "芯片",
                value = profile.soc,
                detail = "${profile.hardware} / ${profile.board}",
                last = true
            )
        }

        SectionTitle("CPU 算力")
        Panel {
            Row(verticalAlignment = Alignment.Bottom) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = Format.decimal(benchmark.gflops),
                        fontSize = 32.sp,
                        lineHeight = 34.sp,
                        fontWeight = FontWeight.Bold,
                        color = Teal
                    )
                    Text(
                        text = "GFLOPS · 多线程浮点",
                        fontSize = 11.sp,
                        color = Muted
                    )
                }
                Surface(
                    color = Color(0xFFE6F7F4),
                    shape = RoundedCornerShape(50)
                ) {
                    Text(
                        text = "${benchmark.tier.label}档",
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = Teal
                    )
                }
            }
            Spacer(Modifier.height(12.dp))
            LinearProgressIndicator(
                progress = (benchmark.gflops / 10.0).coerceIn(0.0, 1.0).toFloat(),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(RoundedCornerShape(3.dp)),
                color = Teal,
                trackColor = Line
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = "${benchmark.threads} 线程 · 每线程 " +
                    "${benchmark.iterationsPerThread / 1_000_000}M 次迭代 · " +
                    "${benchmark.elapsedMs} ms",
                fontSize = 11.5.sp,
                color = Muted
            )
            Text(
                text = "单线程 ${Format.decimal(benchmark.singleGflops)} GFLOPS · " +
                    "并行扩展 ${Format.decimal(benchmark.scaling, 1)}×｜${benchmark.tier.hint}",
                fontSize = 11.5.sp,
                color = Muted
            )
            Text(
                text = "进度条参考刻度 0–10 GFLOPS，仅用于横向比较",
                fontSize = 10.5.sp,
                color = Muted.copy(alpha = 0.8f)
            )
        }

        SectionTitle("建议配置")
        recommendation.items.forEach { item ->
            RecommendationCard(item)
            Spacer(Modifier.height(10.dp))
        }

        SectionTitle("模型文件（可选）")
        ModelSection(profile, model, modelError, onPickModel)

        SectionTitle("真机跑分 · llama.cpp")
        BenchmarkSection(
            model = model,
            modelPath = modelPath,
            copying = copying,
            copyProgress = copyProgress,
            running = benchRunning,
            bench = bench,
            error = benchError,
            onRun = onRunBenchmark
        )

        SectionTitle("长序列压力测试 · 2048 上下文")
        LongRunSection(
            model = model,
            modelPath = modelPath,
            copying = copying,
            running = longRunning,
            result = longRun,
            error = longError,
            onRun = onRunLongBenchmark
        )

        SectionTitle("本机历史跑分")
        HistorySection(history = history)

        if (recommendation.bottlenecks.isNotEmpty()) {
            SectionTitle("风险与瓶颈")
            Panel {
                Column {
                    recommendation.bottlenecks.forEachIndexed { index, text ->
                        Row(Modifier.padding(vertical = 4.dp)) {
                            Text(
                                text = "•",
                                modifier = Modifier.width(14.dp),
                                fontSize = 12.sp,
                                color = Color(0xFFB45309),
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = text,
                                modifier = Modifier.weight(1f),
                                fontSize = 12.sp,
                                lineHeight = 18.sp,
                                color = Color(0xFF374151)
                            )
                        }
                        if (index != recommendation.bottlenecks.lastIndex) {
                            Spacer(Modifier.height(4.dp))
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(22.dp))
        Text("说明", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Muted)
        Spacer(Modifier.height(4.dp))
        Text(
            text = "报告基于当前系统快照与约 1 秒的多线程浮点基准；未选择模型文件时，规模与上下文为档位估算；选择 GGUF 后按文件元数据与张量目录实测，KV cache 按 FP16 计算。真机跑分使用内置 llama.cpp CPU 后端，仅在手动点击后加载模型，不会上传任何文件。",
            fontSize = 11.sp,
            lineHeight = 16.sp,
            color = Muted
        )
        Spacer(Modifier.height(16.dp))
        Button(
            onClick = {
                if (exporting) return@Button
                exporting = true
                scope.launch {
                    try {
                        val bitmap = withContext(Dispatchers.Default) {
                            ReportExporter.render(
                                profile, benchmark, recommendation, model, bench, longRun
                            )
                        }
                        val file = withContext(Dispatchers.IO) {
                            ReportExporter.save(context, bitmap)
                        }
                        Toast.makeText(
                            context, "报告图片已生成：${file.name}", Toast.LENGTH_SHORT
                        ).show()
                        runCatching { ReportExporter.share(context, file) }
                    } catch (error: Throwable) {
                        Toast.makeText(
                            context,
                            "导出失败：${error.message ?: error.javaClass.simpleName}",
                            Toast.LENGTH_LONG
                        ).show()
                    } finally {
                        exporting = false
                    }
                }
            },
            enabled = !exporting,
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp),
            shape = RoundedCornerShape(12.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = Color(0xFF134E4A),
                disabledContainerColor = Line
            )
        ) {
            Text(
                text = if (exporting) "正在生成图片…" else "导出报告图片",
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold
            )
        }
        Spacer(Modifier.height(10.dp))
        Button(
            onClick = onRerun,
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp),
            shape = RoundedCornerShape(12.dp),
            colors = ButtonDefaults.buttonColors(containerColor = Teal)
        ) {
            Text("重新体检", fontSize = 14.sp, fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.height(10.dp))
        Text(
            text = "DeviceFit v0.8 · llama.cpp CPU · 无危险权限",
            modifier = Modifier.fillMaxWidth(),
            fontSize = 10.5.sp,
            color = Muted,
            textAlign = TextAlign.Center
        )
    }
}

@Composable
private fun Header(profile: DeviceProfile) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        LogoBox(38.dp)
        Spacer(Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text("DeviceFit", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Ink)
            Text("端侧大模型设备体检", fontSize = 11.sp, color = Muted)
        }
        Text("v0.8", fontSize = 11.sp, color = Muted)
    }
    Spacer(Modifier.height(14.dp))
    Text(
        text = "${profile.manufacturer} ${profile.model}",
        fontSize = 15.sp,
        fontWeight = FontWeight.SemiBold,
        color = Ink
    )
    Text(
        text = "报告时间 ${formatTime(profile.checkedAt)} · " +
            "Android ${profile.androidRelease} (API ${profile.sdkInt})",
        fontSize = 11.5.sp,
        color = Muted
    )
}

@Composable
private fun VerdictCard(recommendation: Recommendation) {
    val fg = when (recommendation.verdict) {
        Verdict.RUNNABLE -> Color(0xFF0F766E)
        Verdict.MARGINAL -> Color(0xFFB45309)
        Verdict.NOT_RECOMMENDED -> Color(0xFFB91C1C)
    }
    val bg = when (recommendation.verdict) {
        Verdict.RUNNABLE -> Color(0xFFE6F7F4)
        Verdict.MARGINAL -> Color(0xFFFFF4DF)
        Verdict.NOT_RECOMMENDED -> Color(0xFFFDECEC)
    }
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = bg,
        shape = RoundedCornerShape(20.dp)
    ) {
        Column(modifier = Modifier.padding(20.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Surface(color = fg, shape = RoundedCornerShape(50)) {
                    Text(
                        text = recommendation.verdict.label,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.White
                    )
                }
                Spacer(Modifier.weight(1f))
                Text("体检结论", fontSize = 11.sp, color = fg.copy(alpha = 0.7f))
            }
            Spacer(Modifier.height(14.dp))
            Text(
                text = recommendation.headline,
                fontSize = 22.sp,
                lineHeight = 28.sp,
                fontWeight = FontWeight.Bold,
                color = fg
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = recommendation.summary,
                fontSize = 13.sp,
                lineHeight = 19.sp,
                color = fg.copy(alpha = 0.86f)
            )
            Spacer(Modifier.height(14.dp))
            Text(
                text = recommendation.items.joinToString(" · ") { it.value },
                fontSize = 12.5.sp,
                fontWeight = FontWeight.SemiBold,
                color = fg
            )
        }
    }
}

@Composable
private fun RecommendationCard(item: RecommendationItem) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = Color.White,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, Line)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = item.title,
                    modifier = Modifier.weight(1f),
                    fontSize = 11.5.sp,
                    color = Muted
                )
                Text(
                    text = item.value,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    color = Teal
                )
            }
            Spacer(Modifier.height(8.dp))
            Text(
                text = item.reason,
                fontSize = 12.sp,
                lineHeight = 18.sp,
                color = Color(0xFF4B5563)
            )
        }
    }
}

@Composable
private fun ModelSection(
    profile: DeviceProfile,
    model: GgufModelInfo?,
    modelError: String?,
    onPick: () -> Unit
) {
    if (model == null) {
        Panel {
            Column(modifier = Modifier.padding(vertical = 12.dp)) {
                Text(
                    text = "选一个 .gguf 文件，用真实的参数量、量化类型与层数替换档位估算，并算出这台机器能开多大上下文。文件只在本地读取头部，不会上传。",
                    fontSize = 12.sp,
                    lineHeight = 18.sp,
                    color = Color(0xFF4B5563)
                )
                if (modelError != null) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = "解析失败：$modelError",
                        fontSize = 11.5.sp,
                        color = Color(0xFFB91C1C)
                    )
                }
                Spacer(Modifier.height(12.dp))
                Button(
                    onClick = onPick,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(44.dp),
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Teal)
                ) {
                    Text("选择 GGUF 模型", fontSize = 13.5.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
        return
    }

    Panel {
        MetricRow(
            label = "模型",
            value = model.modelName ?: model.fileName,
            detail = "${model.architecture} · ${model.quantLabel} · ${Format.bytes(model.fileSizeBytes)}"
        )
        MetricRow(
            label = "参数",
            value = Format.params(model.parameterCount),
            detail = "权重实测 ${Format.bytes(model.weightBytes)}"
        )
        MetricRow(
            label = "结构",
            value = "${model.blockCount} 层 · ${model.headCount} 头",
            detail = "KV 头 ${model.headCountKv} · head_dim ${model.headDim} · " +
                "原生上下文 ${model.trainedContext}" +
                if (model.contextFromFile) "" else "（文件未声明，按默认值）",
            last = true
        )
    }
    Spacer(Modifier.height(10.dp))
    Panel {
        Column(modifier = Modifier.padding(vertical = 10.dp)) {
            Row(verticalAlignment = Alignment.Bottom) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (model.kvBytesPerToken() > 0) {
                            Format.mb(RecommendationEngine.kvBytesPer1kTokens(model))
                        } else {
                            "无法估算"
                        },
                        fontSize = 26.sp,
                        fontWeight = FontWeight.Bold,
                        color = Teal
                    )
                    Text("KV cache · 每 1K token（FP16）", fontSize = 11.sp, color = Muted)
                }
                Surface(color = Color(0xFFE6F7F4), shape = RoundedCornerShape(50)) {
                    Text(
                        text = if (model.kvBytesPerToken() > 0) {
                            "最多 ${RecommendationEngine.maxContext(profile, model)} 上下文"
                        } else {
                            "结构信息不足"
                        },
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = Teal
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            Text(
                text = "上限按可用内存的 60% 扣除权重与 300 MB 运行时开销后反推，并受文件原生上下文约束。",
                fontSize = 11.sp,
                lineHeight = 16.sp,
                color = Muted
            )
        }
    }
    Spacer(Modifier.height(10.dp))
    Button(
        onClick = onPick,
        modifier = Modifier
            .fillMaxWidth()
            .height(40.dp),
        shape = RoundedCornerShape(12.dp),
        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFF1F5F4), contentColor = Teal)
    ) {
        Text("换一个模型文件", fontSize = 12.5.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun BenchmarkSection(
    model: GgufModelInfo?,
    modelPath: String?,
    copying: Boolean,
    copyProgress: Float?,
    running: Boolean,
    bench: LlamaBenchResult?,
    error: String?,
    onRun: () -> Unit
) {
    val ready = model != null && modelPath != null && !copying
    Panel {
        Column(modifier = Modifier.padding(vertical = 10.dp)) {
            when {
                copying -> {
                    Text(
                        text = "正在把模型复制到应用私有目录" +
                            if (copyProgress != null) {
                                "（${(copyProgress * 100).toInt()}%）"
                            } else "",
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Medium,
                        color = Ink
                    )
                    Spacer(Modifier.height(8.dp))
                    LinearProgressIndicator(
                        progress = copyProgress ?: 0f,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(RoundedCornerShape(3.dp)),
                        color = Teal,
                        trackColor = Line
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "复制完成后才能加载；文件较大时请保持屏幕亮起。",
                        fontSize = 11.sp,
                        color = Muted
                    )
                }
                model == null || modelPath == null -> {
                    Text(
                        text = "先在上方选择一个 .gguf 模型。跑分会用 llama.cpp 的 CPU 后端加载模型，" +
                            "先做 128 token 的 prompt 处理，再连续解码 32 token。",
                        fontSize = 12.sp,
                        lineHeight = 18.sp,
                        color = Color(0xFF4B5563)
                    )
                }
                else -> {
                    if (bench != null) {
                        val tgDrop = bench.tgDropPct
                        val tgDetail = buildString {
                            append("${bench.rounds.size} 轮均值 · ${bench.threads} 线程 · 纯 CPU")
                            if (tgDrop != null) {
                                append("｜首轮 ")
                                append(Format.decimal(bench.tgFirst ?: 0.0, 1))
                                append(" → 末轮 ")
                                append(Format.decimal(bench.tgLast ?: 0.0, 1))
                                append("（")
                                append(if (tgDrop >= 0) "降 " else "升 ")
                                append(Format.decimal(kotlin.math.abs(tgDrop), 1))
                                append("%）")
                            }
                        }
                        MetricRow(
                            label = "生成速度",
                            value = "${Format.decimal(bench.tgTokPerSec, 1)} token/s",
                            detail = tgDetail
                        )
                        MetricRow(
                            label = "处理速度",
                            value = "${Format.decimal(bench.ppTokPerSec, 1)} token/s",
                            detail = "prompt ${bench.ppTokens} token 前向 · 波动 ±${Format.decimal(bench.ppStd, 1)}"
                        )
                        MetricRow(
                            label = "首 token",
                            value = "${Format.decimal(bench.ttftMs, 0)} ms",
                            detail = "均值 · 波动 ±${Format.decimal(bench.ttftStd, 0)} ms"
                        )
                        RoundList(bench = bench)
                        MetricRow(
                            label = "加载耗时",
                            value = "${Format.decimal(bench.loadMs / 1000.0, 2)} s",
                            detail = "mmap 读取权重（仅首轮），后续轮次复用模型"
                        )
                        MetricRow(
                            label = "内存驻留",
                            value = bench.rssPeakMb?.let { "${Format.decimal(it, 0)} MB" } ?: "不可用",
                            detail = buildString {
                                val base = bench.rssBaselineMb
                                val delta = bench.rssDeltaMb
                                when {
                                    base != null && delta != null ->
                                        append("基线 ${Format.decimal(base, 0)} MB，增量 ${if (delta >= 0) "+" else ""}${Format.decimal(delta, 0)} MB")
                                    base != null -> append("基线 ${Format.decimal(base, 0)} MB")
                                    else -> append("系统未暴露进程 RSS")
                                }
                            }
                        )
                        MetricRow(
                            label = "设备温度",
                            value = bench.tempPeakC?.let { "${Format.decimal(it, 1)}°C" } ?: "不可用",
                            detail = buildString {
                                val base = bench.tempBaselineC
                                val delta = bench.tempDeltaC
                                when {
                                    base != null && delta != null ->
                                        append("基线 ${Format.decimal(base, 1)}°C，变化 ${if (delta >= 0) "+" else ""}${Format.decimal(delta, 1)}°C")
                                    base != null -> append("基线 ${Format.decimal(base, 1)}°C")
                                    else -> append("系统未暴露温度传感器")
                                }
                            },
                            last = true
                        )
                    } else if (!running) {
                        Text(
                            text = "尚未跑分。点击后会真实加载模型并占用 CPU 数秒，结果只保存在本机。",
                            fontSize = 12.sp,
                            lineHeight = 18.sp,
                            color = Color(0xFF4B5563)
                        )
                    }
                }
            }

            if (running) {
                Spacer(Modifier.height(10.dp))
                LinearProgressIndicator(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                        .clip(RoundedCornerShape(3.dp)),
                    color = Teal,
                    trackColor = Line
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "正在加载模型并跑分，期间 CPU 会满载…",
                    fontSize = 11.sp,
                    color = Muted
                )
            }

            if (error != null) {
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "跑分失败：$error",
                    fontSize = 11.5.sp,
                    lineHeight = 16.sp,
                    color = Color(0xFFB91C1C)
                )
            }

            Spacer(Modifier.height(12.dp))
            Button(
                onClick = onRun,
                enabled = ready && !running,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(44.dp),
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Teal)
            ) {
                Text(
                    text = when {
                        running -> "跑分进行中…"
                        bench != null -> "重新跑分"
                        else -> "运行真机跑分"
                    },
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}

@Composable
private fun LongRunSection(
    model: GgufModelInfo?,
    modelPath: String?,
    copying: Boolean,
    running: Boolean,
    result: LongRunResult?,
    error: String?,
    onRun: () -> Unit
) {
    val ready = model != null && modelPath != null && !copying
    Panel {
        Column(modifier = Modifier.padding(vertical = 10.dp)) {
            when {
                model == null || modelPath == null -> {
                    Text(
                        text = "先在上方选择一个 .gguf 模型。长序列测试会用 2048 上下文，" +
                            "先做 128 token 的 prompt 处理，再连续生成 256 token，约需 20–30 秒。",
                        fontSize = 12.sp,
                        lineHeight = 18.sp,
                        color = Color(0xFF4B5563)
                    )
                }
                else -> {
                    if (result != null) {
                        MetricRow(
                            label = "首 token",
                            value = "${Format.decimal(result.ttftMs, 0)} ms",
                            detail = "上下文 ${result.ctxSize} · prompt ${result.ppTokens} token"
                        )
                        MetricRow(
                            label = "生成速度",
                            value = "${Format.decimal(result.tgTokPerSec, 1)} token/s",
                            detail = "连续 ${result.genTokens} token 的平均值"
                        )
                        MetricRow(
                            label = "分段速度",
                            value = "${Format.decimal(result.chunkFirst ?: 0.0, 1)} → " +
                                "${Format.decimal(result.chunkLast ?: 0.0, 1)} token/s",
                            detail = buildString {
                                append("${result.chunkTps.size} 段：")
                                append(result.chunkTps.joinToString(" / ") {
                                    Format.decimal(it, 1)
                                })
                                val drop = result.chunkDropPct
                                if (drop != null) {
                                    append("（")
                                    append(if (drop >= 0) "降 " else "升 ")
                                    append(Format.decimal(kotlin.math.abs(drop), 1))
                                    append("%）")
                                }
                            }
                        )
                        MetricRow(
                            label = "内存走势",
                            value = result.rssPeakMb?.let { "峰值 ${Format.decimal(it, 0)} MB" }
                                ?: "不可用",
                            detail = buildString {
                                val start = result.rssStartMb
                                val end = result.rssEndMb
                                val delta = result.rssDeltaMb
                                when {
                                    start != null && end != null && delta != null ->
                                        append("起始 ${Format.decimal(start, 0)} → 结束 " +
                                            "${Format.decimal(end, 0)} MB（${if (delta >= 0) "+" else ""}" +
                                            "${Format.decimal(delta, 0)} MB）")
                                    else -> append("系统未暴露进程 RSS")
                                }
                            }
                        )
                        MetricRow(
                            label = "设备温度",
                            value = result.tempPeakC?.let { "${Format.decimal(it, 1)}°C" }
                                ?: "不可用",
                            detail = buildString {
                                val base = result.tempBaselineC
                                val delta = result.tempDeltaC
                                when {
                                    base != null && delta != null ->
                                        append("基线 ${Format.decimal(base, 1)}°C，变化 " +
                                            "${if (delta >= 0) "+" else ""}${Format.decimal(delta, 1)}°C")
                                    base != null -> append("基线 ${Format.decimal(base, 1)}°C")
                                    else -> append("系统未暴露温度传感器")
                                }
                            },
                            last = true
                        )
                    } else if (!running) {
                        Text(
                            text = "尚未运行。固定 2048 上下文连续生成 256 token，" +
                                "比短跑分更能暴露降频与内存增长，期间 CPU 会满载约 20–30 秒。",
                            fontSize = 12.sp,
                            lineHeight = 18.sp,
                            color = Color(0xFF4B5563)
                        )
                    }
                }
            }

            if (running) {
                Spacer(Modifier.height(10.dp))
                LinearProgressIndicator(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                        .clip(RoundedCornerShape(3.dp)),
                    color = Teal,
                    trackColor = Line
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "正在连续生成 256 token，期间 CPU 会满载…",
                    fontSize = 11.sp,
                    color = Muted
                )
            }

            if (error != null) {
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "长序列测试失败：$error",
                    fontSize = 11.5.sp,
                    lineHeight = 16.sp,
                    color = Color(0xFFB91C1C)
                )
            }

            Spacer(Modifier.height(12.dp))
            Button(
                onClick = onRun,
                enabled = ready && !running,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(44.dp),
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Teal)
            ) {
                Text(
                    text = when {
                        running -> "长序列测试中…"
                        result != null -> "重新运行长序列测试"
                        else -> "运行长序列测试"
                    },
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}

@Composable
private fun HistorySection(history: List<BenchmarkRecord>) {
    val recent = BenchmarkHistory.recent(history)
    Panel {
        Column(modifier = Modifier.padding(vertical = 10.dp)) {
            if (recent.isEmpty()) {
                Text(
                    text = "还没有历史记录。完成一次真机跑分或长序列测试后，结果会自动保存在本机" +
                        "（最多 20 条），并用于回填「风险与瓶颈」中的实测建议。",
                    fontSize = 12.sp,
                    lineHeight = 18.sp,
                    color = Color(0xFF4B5563)
                )
            } else {
                recent.forEachIndexed { index, record ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 8.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "${formatHistoryTime(record.timestamp)} · " +
                                    record.modelLabel,
                                fontSize = 12.sp,
                                lineHeight = 17.sp,
                                fontWeight = FontWeight.Medium,
                                color = Ink,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = buildString {
                                    append("${record.quant} · ${record.threads} 线程")
                                    if (record.longTgTokPerSec != null) {
                                        append(" · 长序列 ")
                                        append(Format.decimal(record.tgTokPerSec, 1))
                                        record.ctxSize?.let { append("（$it 上下文）") }
                                    }
                                    append(" · 首 token ")
                                    append(Format.decimal(record.ttftMs, 0))
                                    append(" ms")
                                },
                                fontSize = 11.sp,
                                lineHeight = 16.sp,
                                color = Muted
                            )
                        }
                        Spacer(Modifier.width(10.dp))
                        Text(
                            text = "${Format.decimal(record.displayTg, 1)} tok/s",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                            color = Teal
                        )
                    }
                    if (index != recent.lastIndex) {
                        HorizontalDivider(color = Line, thickness = 1.dp)
                    }
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "仅保存在本机偏好设置中，最新 5 条展示、最多保留 20 条。",
                    fontSize = 10.5.sp,
                    color = Muted
                )
            }
        }
    }
}

@Composable
private fun RoundList(bench: LlamaBenchResult) {
    Spacer(Modifier.height(6.dp))
    Text(
        text = "各轮明细",
        fontSize = 11.sp,
        fontWeight = FontWeight.SemiBold,
        color = Ink
    )
    Spacer(Modifier.height(4.dp))
    bench.rounds.forEach { round ->
        Text(
            text = "R${round.index}  生成 ${Format.decimal(round.tgTokPerSec, 1)} · " +
                "处理 ${Format.decimal(round.ppTokPerSec, 1)} · " +
                "首 token ${Format.decimal(round.ttftMs, 0)} ms",
            fontSize = 11.sp,
            color = Muted
        )
    }
    Spacer(Modifier.height(4.dp))
}

@Composable
private fun Panel(content: @Composable () -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = Color.White,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, Line)
    ) {
        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
            content()
        }
    }
}

@Composable
private fun MetricRow(
    label: String,
    value: String,
    detail: String? = null,
    last: Boolean = false
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 9.dp),
        verticalAlignment = Alignment.Top
    ) {
        Text(
            text = label,
            modifier = Modifier
                .width(58.dp)
                .padding(top = 2.dp),
            fontSize = 11.5.sp,
            color = Muted
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = value,
                fontSize = 13.5.sp,
                lineHeight = 19.sp,
                fontWeight = FontWeight.Medium,
                color = Ink
            )
            if (detail != null) {
                Spacer(Modifier.height(2.dp))
                Text(
                    text = detail,
                    fontSize = 11.5.sp,
                    lineHeight = 16.sp,
                    color = Muted
                )
            }
        }
    }
    if (!last) {
        HorizontalDivider(color = Line, thickness = 1.dp)
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text = text,
        modifier = Modifier.padding(top = 22.dp, bottom = 10.dp),
        fontSize = 11.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = 0.8.sp,
        color = Muted
    )
}

@Composable
private fun LogoBox(size: Dp) {
    Box(
        modifier = Modifier
            .size(size)
            .clip(RoundedCornerShape(size * 0.3f))
            .background(Teal),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = "DF",
            fontSize = (size.value * 0.36f).sp,
            fontWeight = FontWeight.Black,
            color = Color.White
        )
    }
}

private fun vulkanLabel(gpu: GpuInfo): String = when {
    !gpu.vulkanSupported -> "Vulkan 不支持"
    gpu.vulkanVersion == null -> "Vulkan 支持"
    gpu.vulkanLevel != null -> "Vulkan ${gpu.vulkanVersion}（level ${gpu.vulkanLevel}）"
    else -> "Vulkan ${gpu.vulkanVersion}"
}

private fun formatTime(millis: Long): String =
    SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date(millis))

private fun formatHistoryTime(millis: Long): String =
    SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()).format(Date(millis))
