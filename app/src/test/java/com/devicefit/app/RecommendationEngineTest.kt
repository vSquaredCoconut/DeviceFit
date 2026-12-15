package com.devicefit.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 建议引擎是纯 Kotlin 逻辑，可以脱离 Android 直接跑单测。
 * 这里锁住 v0.8 的量化文案缺陷：Q8 / F16 这类高精度文件不应再被建议「换 Q8」。
 */
class RecommendationEngineTest {

    private val gb = 1024L * 1024 * 1024

    private fun profile(availableBytes: Long, totalBytes: Long = 8 * gb) = DeviceProfile(
        manufacturer = "Test",
        model = "Device",
        device = "test",
        soc = "test-soc",
        hardware = "test-hw",
        board = "test-board",
        androidRelease = "14",
        sdkInt = 34,
        abis = listOf("arm64-v8a"),
        is64Bit = true,
        totalRamBytes = totalBytes,
        availableRamBytes = availableBytes,
        isLowRamDevice = false,
        cpuCores = 8,
        cpuPhysicalCores = 8,
        cpuMaxFreqMhz = 2400,
        cpuClusterLabel = "8×2.40 GHz",
        cpuHardware = "test-hw",
        performanceCores = 4,
        gpu = GpuInfo("Test GPU", "Test", "3.2", true, "1.1", 1),
        storageTotalBytes = 64 * gb,
        storageAvailableBytes = 20 * gb,
        checkedAt = 0L
    )

    private fun benchmark(gflops: Double) = CpuBenchmarkResult(
        threads = 4,
        iterationsPerThread = 1_000_000,
        elapsedMs = 1000,
        gflops = gflops,
        singleGflops = gflops / 3.0,
        scaling = 3.0,
        tier = CpuTier.fromGflops(gflops)
    )

    private fun model(quant: String, weightBytes: Long) = GgufModelInfo(
        fileName = "test-model.gguf",
        fileSizeBytes = weightBytes,
        architecture = "llama",
        modelName = "test-model",
        quantLabel = quant,
        parameterCount = 1_500_000_000L,
        weightBytes = weightBytes,
        blockCount = 28,
        embeddingLength = 2048,
        headCount = 16,
        headCountKv = 8,
        trainedContext = 4096,
        contextFromFile = true,
        hasTensorStats = true
    )

    private fun Recommendation.quantReason(): String =
        items.first { it.title == "量化档位" }.reason

    @Test
    fun q8ModelIsNotAdvisedToSwitchToQ8() {
        val recommendation = RecommendationEngine.evaluateForModel(
            profile(availableBytes = 6 * gb),
            benchmark(3.0),
            model("Q8_0", 1_700_000_000L)
        )
        val reason = recommendation.quantReason()
        assertFalse("Q8 文件不应再提示「换 Q8」：$reason", reason.contains("换 Q8"))
        assertTrue("应改为降 Q4 的方向：$reason", reason.contains("Q4"))
    }

    @Test
    fun f16ModelIsTreatedAsHighPrecision() {
        val recommendation = RecommendationEngine.evaluateForModel(
            profile(availableBytes = 8 * gb),
            benchmark(3.0),
            model("F16", 3_000_000_000L)
        )
        val reason = recommendation.quantReason()
        assertFalse("F16 文件不应再提示「换 Q8」：$reason", reason.contains("换 Q8"))
        assertTrue("应改为降 Q4 的方向：$reason", reason.contains("Q4"))
    }

    @Test
    fun lowBitModelOnTightMemoryKeepsLowBitAdvice() {
        val recommendation = RecommendationEngine.evaluateForModel(
            profile(availableBytes = 3 * gb),
            benchmark(3.0),
            model("Q4_K_M", 2_000_000_000L)
        )
        val reason = recommendation.quantReason()
        assertTrue("内存不足时应明确说明撑不住 Q8：$reason", reason.contains("不足以支撑"))
    }

    @Test
    fun lowBitModelOnLargeMemorySuggestsUpgradingToQ8() {
        val recommendation = RecommendationEngine.evaluateForModel(
            profile(availableBytes = 16 * gb, totalBytes = 24 * gb),
            benchmark(6.0),
            model("Q4_K_M", 400_000_000L)
        )
        val reason = recommendation.quantReason()
        assertTrue("内存充裕时应给出换 Q8 的正向建议：$reason", reason.contains("容得下 Q8"))
        assertFalse("内存充裕时不应说「不足以支撑」：$reason", reason.contains("不足以支撑"))
    }

    @Test
    fun oversizedModelIsNotRecommended() {
        val recommendation = RecommendationEngine.evaluateForModel(
            profile(availableBytes = 4 * gb),
            benchmark(3.0),
            model("Q4_K_M", 8_000_000_000L)
        )
        assertEquals(Verdict.NOT_RECOMMENDED, recommendation.verdict)
    }
}
