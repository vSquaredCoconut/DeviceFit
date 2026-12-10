package com.devicefit.app

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

enum class Phase { INSPECTING, BENCHMARKING, ERROR, DONE }

data class UiState(
    val phase: Phase,
    val profile: DeviceProfile? = null,
    val benchmark: CpuBenchmarkResult? = null,
    val recommendation: Recommendation? = null,
    val error: String? = null
)

class DeviceFitViewModel(application: Application) : AndroidViewModel(application) {

    var state by mutableStateOf(UiState(Phase.INSPECTING))
        private set

    private var checkJob: Job? = null

    init {
        runCheck()
    }

    fun runCheck() {
        checkJob?.cancel()
        checkJob = viewModelScope.launch {
            state = UiState(Phase.INSPECTING)
            try {
                val profile = DeviceInspector(getApplication()).inspect()
                state = UiState(Phase.BENCHMARKING, profile = profile)

                val benchmark = CpuBenchmark().run(profile.cpuCores)
                val recommendation = RecommendationEngine.evaluate(profile, benchmark)
                state = UiState(
                    phase = Phase.DONE,
                    profile = profile,
                    benchmark = benchmark,
                    recommendation = recommendation
                )
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Throwable) {
                state = UiState(
                    phase = Phase.ERROR,
                    error = error.message ?: error.javaClass.simpleName
                )
            }
        }
    }
}
