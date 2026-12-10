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
import java.io.IOException

enum class Phase { INSPECTING, BENCHMARKING, ERROR, DONE }

data class UiState(
    val phase: Phase,
    val profile: DeviceProfile? = null,
    val benchmark: CpuBenchmarkResult? = null,
    val recommendation: Recommendation? = null,
    val model: GgufModelInfo? = null,
    val modelError: String? = null,
    val error: String? = null
)

class DeviceFitViewModel(application: Application) : AndroidViewModel(application) {

    var state by mutableStateOf(UiState(Phase.INSPECTING))
        private set

    private var checkJob: Job? = null
    private var modelJob: Job? = null

    init {
        runCheck()
    }

    fun runCheck() {
        checkJob?.cancel()
        val loadedModel = state.model
        checkJob = viewModelScope.launch {
            state = UiState(Phase.INSPECTING, model = loadedModel)
            try {
                val profile = DeviceInspector(getApplication()).inspect()
                state = UiState(Phase.BENCHMARKING, profile = profile, model = loadedModel)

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
                    recommendation = recommendation,
                    model = loadedModel
                )
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Throwable) {
                state = UiState(
                    phase = Phase.ERROR,
                    error = error.message ?: error.javaClass.simpleName,
                    model = loadedModel
                )
            }
        }
    }

    fun loadModel(uri: Uri) {
        val profile = state.profile ?: return
        val benchmark = state.benchmark ?: return
        modelJob?.cancel()
        modelJob = viewModelScope.launch {
            state = state.copy(modelError = null)
            try {
                val info = withContext(Dispatchers.IO) {
                    val resolver = getApplication<Application>().contentResolver
                    val name = queryDisplayName(resolver, uri)
                        ?: uri.lastPathSegment
                        ?: "model.gguf"
                    val size = querySize(resolver, uri)
                    resolver.openInputStream(uri)?.use { input ->
                        GgufParser.parse(input, size, name)
                    } ?: throw IOException("无法读取所选文件")
                }
                val currentProfile = state.profile ?: profile
                val currentBenchmark = state.benchmark ?: benchmark
                state = state.copy(
                    model = info,
                    modelError = null,
                    recommendation = RecommendationEngine.evaluateForModel(
                        currentProfile, currentBenchmark, info
                    )
                )
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Throwable) {
                state = state.copy(
                    modelError = error.message ?: error.javaClass.simpleName
                )
            }
        }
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
