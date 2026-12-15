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
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.util.concurrent.Executors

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

    /**
     * 复制进度单独放在 StateFlow 里：IO 线程只写这一个字段，
     * 不再对整份 UiState 做 read-modify-write，避免与主线程的更新互相覆盖。
     */
    private val _copyProgress = MutableStateFlow<Float?>(null)
    val copyProgress: StateFlow<Float?> = _copyProgress.asStateFlow()

    /** 模型缓存占用，供结果页展示并提供删除入口。 */
    private val _cacheBytes = MutableStateFlow(0L)
    val cacheBytes: StateFlow<Long> = _cacheBytes.asStateFlow()

    private var checkJob: Job? = null
    private var modelJob: Job? = null
    private var benchJob: Job? = null
    private var longJob: Job? = null

    init {
        bootstrap()
    }

    /**
     * 启动时先校验持久化的活动模型（并把 `.part` 与孤儿文件一起清掉），再跑体检。
     * 这样重启后不用重新复制几百 MB，也不会把上一次的缓存留成垃圾。
     */
    private fun bootstrap() {
        viewModelScope.launch {
            val restored = withContext(Dispatchers.IO) { restoreModel() }
            if (restored != null) {
                state = state.copy(model = restored.info, modelPath = restored.path)
            }
            refreshCacheBytes()
            runCheck()
        }
    }

    private data class RestoredModel(val info: GgufModelInfo, val path: String)

    private fun restoreModel(): RestoredModel? {
        val context = getApplication<Application>()
        val stored = ModelStore.load(context)
        // 没有活动记录时 activePath 传 null，目录里的文件全部按孤儿清理。
        ModelStore.cleanup(context, stored?.path)
        if (stored == null) return null
        val file = File(stored.path)
        if (!file.isFile || stored.fileSizeBytes <= 0L || file.length() != stored.fileSizeBytes) {
            ModelStore.clear(context)
            file.delete()
            return null
        }
        return runCatching {
            val info = file.inputStream().use { input ->
                GgufParser.parse(input, file.length(), stored.fileName)
            }
            RestoredModel(info, file.absolutePath)
        }.getOrElse {
            // 头部损坏或格式不兼容：清掉记录与文件，回到「未选模型」。
            ModelStore.clear(context)
            file.delete()
            null
        }
    }

    private suspend fun refreshCacheBytes() {
        _cacheBytes.value = withContext(Dispatchers.IO) {
            ModelStore.usageBytes(getApplication())
        }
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
        if (state.benchRunning || state.longRunning) return
        modelJob?.cancel()
        benchJob?.cancel()
        longJob?.cancel()
        modelJob = viewModelScope.launch {
            _copyProgress.value = null
            state = state.copy(
                modelError = null,
                modelPath = null,
                copying = false,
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

                state = state.copy(model = info, copying = true)
                _copyProgress.value = 0f
                val localPath = withContext(Dispatchers.IO) {
                    copyToPrivateDir(resolver, uri, info).also { path ->
                        ModelStore.save(
                            getApplication(),
                            ModelStore.Stored(
                                path = path,
                                fileName = info.fileName,
                                fileSizeBytes = File(path).length()
                            )
                        )
                    }
                }
                refreshCacheBytes()
                _copyProgress.value = null

                val currentProfile = state.profile ?: profile
                val currentBenchmark = state.benchmark ?: benchmark
                state = state.copy(
                    model = info,
                    modelPath = localPath,
                    copying = false,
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
                _copyProgress.value = null
                state = state.copy(
                    copying = false,
                    modelError = error.message ?: error.javaClass.simpleName
                )
            }
        }
    }

    /**
     * 删除当前模型，释放缓存目录占用，并把建议回落到「档位估算」。
     * 跑分或复制进行中直接忽略，避免删掉 native 正在 mmap 的文件。
     */
    fun removeModel() {
        if (state.copying || state.benchRunning || state.longRunning) return
        val path = state.modelPath ?: return
        val profile = state.profile
        val benchmark = state.benchmark
        modelJob?.cancel()
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                ModelStore.delete(getApplication(), path)
                ModelStore.clear(getApplication())
            }
            _copyProgress.value = null
            _cacheBytes.value = 0L
            state = state.copy(
                model = null,
                modelPath = null,
                copying = false,
                modelError = null,
                bench = null,
                benchError = null,
                longRun = null,
                longError = null,
                benchRunning = false,
                longRunning = false,
                recommendation = if (profile != null && benchmark != null) {
                    RecommendationEngine.evaluate(profile, benchmark)
                } else {
                    state.recommendation
                }
            )
        }
    }

    fun runBenchmark() {
        val profile = state.profile ?: return
        val model = state.model ?: return
        val path = state.modelPath ?: return
        // 两个 native 入口互斥：同一时刻只允许一路跑分，否则会各加载一份模型并交叉释放 backend。
        if (state.benchRunning || state.longRunning) return
        benchJob?.cancel()
        benchJob = viewModelScope.launch {
            state = state.copy(benchRunning = true, benchError = null)
            try {
                val baseline = withContext(Dispatchers.IO) { SystemProbe.sample() }
                val threads = RecommendationEngine.threadsFor(profile, model)
                val raw = withContext(nativeDispatcher) {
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
        // 与短跑分互斥：长序列同样要 init/free backend，两路并发会交叉释放。
        if (state.longRunning || state.benchRunning) return
        longJob?.cancel()
        longJob = viewModelScope.launch {
            state = state.copy(longRunning = true, longError = null)
            try {
                val baseline = withContext(Dispatchers.IO) { SystemProbe.sample() }
                val threads = RecommendationEngine.threadsFor(profile, model)
                val raw = withContext(nativeDispatcher) {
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

        // 只保留当前模型，避免多份 400 MB 文件占满存储；.part 由 ModelStore 在启动时统一清理。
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
                            // 只写这个线程安全的单字段，不再读改写整份 UiState。
                            _copyProgress.value = percent / 100f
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

    private companion object {
        /**
         * 所有 native 跑分都在这条单线程上串行执行。两个入口共用同一个线程，
         * 因此 llama_backend_init / llama_backend_free 不可能交叉，从结构上排除 use-after-free；
         * 同时也不占用 Dispatchers.Default，避免和 Compose 测量抢线程。
         */
        val nativeDispatcher: CoroutineDispatcher =
            Executors.newSingleThreadExecutor { runnable ->
                Thread(runnable, "devicefit-native")
            }.asCoroutineDispatcher()
    }
}
