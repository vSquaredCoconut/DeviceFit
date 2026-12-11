package com.devicefit.app

import android.app.Application
import android.content.ContentResolver
import android.net.Uri
import android.provider.OpenableColumns
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

enum class Phase { INSPECTING, BENCHMARKING, ERROR, DONE }

data class UiState(
    val phase: Phase,
    val profile: DeviceProfile? = null,
    val benchmark: CpuBenchmarkResult? = null,
    val recommendation: Recommendation? = null,
    val model: GgufModelInfo? = null,
    val modelError: String? = null,
    val modelPath: String? = null,
    val copying: Boolean = false,
    val copyProgress: Float? = null,
    val benchRunning: Boolean = false,
    val bench: LlamaBenchResult? = null,
    val benchError: String? = null,
    val longRunning: Boolean = false,
    val longRun: LongRunResult? = null,
    val longError: String? = null,
    val history: List<BenchmarkRecord> = emptyList(),
    val error: String? = null
)

class DeviceFitViewModel(application: Application) : AndroidViewModel(application) {

    var state by mutableStateOf(
        UiState(Phase.INSPECTING, history = BenchmarkHistory.load(application))
    )
        private set

    private var checkJob: Job? = null
    private var modelJob: Job? = null
    private var benchJob: Job? = null
    private var longJob: Job? = null

    init {
        runCheck()
    }

    fun runCheck() {
        checkJob?.cancel()
        benchJob?.cancel()
        longJob?.cancel()
        val loadedModel = state.model
        val loadedPath = state.modelPath
        val loadedBench = state.bench
        val loadedLong = state.longRun
        val loadedHistory = state.history
        checkJob = viewModelScope.launch {
            state = UiState(
                Phase.INSPECTING,
                model = loadedModel,
                modelPath = loadedPath,
                bench = loadedBench,
                longRun = loadedLong,
                history = loadedHistory
            )
            try {
                val profile = DeviceInspector(getApplication()).inspect()
                state = UiState(
                    Phase.BENCHMARKING,
                    profile = profile,
                    model = loadedModel,
                    modelPath = loadedPath,
                    bench = loadedBench,
                    longRun = loadedLong,
                    history = loadedHistory
                )

                val benchmark = CpuBenchmark().run(profile.cpuCores)
                val recommendation = if (loadedModel != null) {
                    RecommendationEngine.evaluateForModel(profile, benchmark, loadedModel)
                } else {
                    RecommendationEngine.evaluate(profile, benchmark)
                }
                state = UiState(
                    phase = Phase.DONE,
                    profile = profile,
                    benchmark = benchmark,
                    recommendation = if (loadedModel != null) {
                        RecommendationEngine.withMeasured(
                            recommendation, loadedHistory, loadedModel.fileName
                        )
                    } else recommendation,
                    model = loadedModel,
                    modelPath = loadedPath,
                    bench = loadedBench,
                    longRun = loadedLong,
                    history = loadedHistory
                )
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Throwable) {
                state = UiState(
                    phase = Phase.ERROR,
                    error = error.message ?: error.javaClass.simpleName,
                    model = loadedModel,
                    modelPath = loadedPath,
                    bench = loadedBench,
                    longRun = loadedLong,
                    history = loadedHistory
                )
            }
        }
    }

    fun loadModel(uri: Uri) {
        val profile = state.profile ?: return
        val benchmark = state.benchmark ?: return
        modelJob?.cancel()
        benchJob?.cancel()
        longJob?.cancel()
        modelJob = viewModelScope.launch {
            state = state.copy(
                modelError = null,
                modelPath = null,
                copying = false,
                copyProgress = null,
                bench = null,
                benchRunning = false,
                benchError = null,
                longRun = null,
                longRunning = false,
                longError = null
            )
            try {
                val resolver = getApplication<Application>().contentResolver
                val name = queryDisplayName(resolver, uri)
                    ?: uri.lastPathSegment
                    ?: "model.gguf"
                val size = querySize(resolver, uri)

                val info = withContext(Dispatchers.IO) {
                    resolver.openInputStream(uri)?.use { input ->
                        GgufParser.parse(input, size, name)
                    } ?: throw IOException("无法读取所选文件")
                }

                state = state.copy(model = info, copying = true, copyProgress = 0f)
                val localPath = withContext(Dispatchers.IO) { copyToPrivateDir(resolver, uri, info) }

                val currentProfile = state.profile ?: profile
                val currentBenchmark = state.benchmark ?: benchmark
                state = state.copy(
                    model = info,
                    modelPath = localPath,
                    copying = false,
                    copyProgress = null,
                    modelError = null,
                    recommendation = RecommendationEngine.withMeasured(
                        RecommendationEngine.evaluateForModel(
                            currentProfile, currentBenchmark, info
                        ),
                        state.history,
                        info.fileName
                    )
                )
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Throwable) {
                state = state.copy(
                    copying = false,
                    copyProgress = null,
                    modelError = error.message ?: error.javaClass.simpleName
                )
            }
        }
    }

    fun runBenchmark() {
        val profile = state.profile ?: return
        val model = state.model ?: return
        val path = state.modelPath ?: return
        if (state.benchRunning) return
        benchJob?.cancel()
        benchJob = viewModelScope.launch {
            state = state.copy(benchRunning = true, benchError = null)
            try {
                val baseline = withContext(Dispatchers.IO) { SystemProbe.sample() }
                val threads = RecommendationEngine.threadsFor(profile, model)
                val raw = withContext(Dispatchers.Default) {
                    LlamaBenchmark.run(path, threads)
                }
                val peak = withContext(Dispatchers.IO) { SystemProbe.sample() }
                val result = raw.copy(
                    rssBaselineMb = baseline.rssMb,
                    rssPeakMb = peak.rssMb ?: baseline.rssMb,
                    tempBaselineC = baseline.tempC,
                    tempPeakC = peak.tempC ?: baseline.tempC
                )
                val records = withContext(Dispatchers.IO) {
                    BenchmarkHistory.append(
                        getApplication(),
                        BenchmarkRecord(
                            timestamp = System.currentTimeMillis(),
                            device = "${profile.manufacturer} ${profile.model}",
                            modelLabel = model.fileName,
                            quant = model.quantLabel,
                            threads = threads,
                            tgTokPerSec = result.tgMean,
                            ppTokPerSec = result.ppMean,
                            ttftMs = result.ttftMean
                        )
                    )
                }
                state = state.copy(
                    benchRunning = false,
                    bench = result,
                    benchError = null,
                    history = records,
                    recommendation = state.recommendation?.let {
                        RecommendationEngine.withMeasured(it, records, model.fileName)
                    } ?: state.recommendation
                )
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Throwable) {
                state = state.copy(
                    benchRunning = false,
                    benchError = error.message ?: error.javaClass.simpleName
                )
            }
        }
    }

    /**
     * 长序列压力测试：固定 2048 上下文，连续生成 256 token，
     * 期间 native 层按段采样生成速度与进程 RSS。
     */
    fun runLongBenchmark() {
        val profile = state.profile ?: return
        val model = state.model ?: return
        val path = state.modelPath ?: return
        if (state.longRunning) return
        longJob?.cancel()
        longJob = viewModelScope.launch {
            state = state.copy(longRunning = true, longError = null)
            try {
                val baseline = withContext(Dispatchers.IO) { SystemProbe.sample() }
                val threads = RecommendationEngine.threadsFor(profile, model)
                val raw = withContext(Dispatchers.Default) {
                    LlamaBenchmark.runLong(path, threads)
                }
                val peak = withContext(Dispatchers.IO) { SystemProbe.sample() }
                val result = raw.copy(
                    tempBaselineC = baseline.tempC,
                    tempPeakC = peak.tempC ?: baseline.tempC
                )
                val records = withContext(Dispatchers.IO) {
                    BenchmarkHistory.append(
                        getApplication(),
                        BenchmarkRecord(
                            timestamp = System.currentTimeMillis(),
                            device = "${profile.manufacturer} ${profile.model}",
                            modelLabel = model.fileName,
                            quant = model.quantLabel,
                            threads = threads,
                            tgTokPerSec = result.tgTokPerSec,
                            ppTokPerSec = result.ppTokPerSec,
                            ttftMs = result.ttftMs,
                            longTgTokPerSec = result.tgTokPerSec,
                            ctxSize = result.ctxSize
                        )
                    )
                }
                state = state.copy(
                    longRunning = false,
                    longRun = result,
                    longError = null,
                    history = records,
                    recommendation = state.recommendation?.let {
                        RecommendationEngine.withMeasured(it, records, model.fileName)
                    } ?: state.recommendation
                )
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Throwable) {
                state = state.copy(
                    longRunning = false,
                    longError = error.message ?: error.javaClass.simpleName
                )
            }
        }
    }

    /**
     * 把 SAF 选中的模型复制到应用私有目录，native 层只能读绝对路径。
     * llama.cpp 需要可 seek 的普通文件，ContentResolver 的流不满足。
     */
    private fun copyToPrivateDir(
        resolver: ContentResolver,
        uri: Uri,
        info: GgufModelInfo
    ): String {
        val dir = File(getApplication<Application>().filesDir, "models")
        if (!dir.exists() && !dir.mkdirs()) {
            throw IOException("无法创建模型缓存目录")
        }
        val safeName = info.fileName.replace(Regex("[^A-Za-z0-9._-]"), "_")
            .ifBlank { "model.gguf" }
        val target = File(dir, safeName)
        if (target.exists() && target.length() == info.fileSizeBytes && info.fileSizeBytes > 0) {
            return target.absolutePath
        }

        // 只保留当前模型，避免多份 400 MB 文件占满存储。
        dir.listFiles()?.forEach { file ->
            if (file.name != target.name && !file.name.endsWith(".part")) {
                file.delete()
            }
        }

        val part = File(dir, "$safeName.part")
        var copied = 0L
        var lastPercent = -1
        resolver.openInputStream(uri)?.use { input ->
            part.outputStream().use { output ->
                val buffer = ByteArray(1 shl 20)
                while (true) {
                    val read = input.read(buffer)
                    if (read <= 0) break
                    output.write(buffer, 0, read)
                    copied += read
                    if (info.fileSizeBytes > 0) {
                        val percent = (copied * 100 / info.fileSizeBytes).toInt()
                        if (percent != lastPercent) {
                            lastPercent = percent
                            state = state.copy(copyProgress = percent / 100f)
                        }
                    }
                }
            }
        } ?: throw IOException("无法读取所选文件")

        if (part.length() != info.fileSizeBytes && info.fileSizeBytes > 0) {
            part.delete()
            throw IOException("复制不完整：${part.length()} / ${info.fileSizeBytes} 字节")
        }
        if (target.exists()) {
            target.delete()
        }
        if (!part.renameTo(target)) {
            part.delete()
            throw IOException("无法保存模型到应用私有目录")
        }
        return target.absolutePath
    }

    private fun queryDisplayName(resolver: ContentResolver, uri: Uri): String? {
        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (!cursor.moveToFirst()) return null
            val index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (index >= 0) return cursor.getString(index)
        }
        return null
    }

    private fun querySize(resolver: ContentResolver, uri: Uri): Long {
        resolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { cursor ->
            if (!cursor.moveToFirst()) return 0L
            val index = cursor.getColumnIndex(OpenableColumns.SIZE)
            if (index >= 0) return cursor.getLong(index)
        }
        return 0L
    }
}
