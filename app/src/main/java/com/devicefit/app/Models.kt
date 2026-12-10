package com.devicefit.app

import java.util.Locale

data class GpuInfo(
    val renderer: String,
    val vendor: String,
    val glesVersion: String,
    val vulkanSupported: Boolean,
    val vulkanVersion: String?,
    val vulkanLevel: Int?
)

data class DeviceProfile(
    val manufacturer: String,
    val model: String,
    val device: String,
    val soc: String,
    val hardware: String,
    val board: String,
    val androidRelease: String,
    val sdkInt: Int,
    val abis: List<String>,
    val is64Bit: Boolean,
    val totalRamBytes: Long,
    val availableRamBytes: Long,
    val isLowRamDevice: Boolean,
    val cpuCores: Int,
    val cpuPhysicalCores: Int,
    val cpuMaxFreqMhz: Int,
    val cpuClusterLabel: String,
    val cpuHardware: String,
    val performanceCores: Int,
    val gpu: GpuInfo,
    val storageTotalBytes: Long,
    val storageAvailableBytes: Long,
    val checkedAt: Long
)

data class CpuBenchmarkResult(
    val threads: Int,
    val iterationsPerThread: Int,
    val elapsedMs: Long,
    val gflops: Double,
    val singleGflops: Double,
    val scaling: Double,
    val tier: CpuTier
)

enum class CpuTier(val label: String, val hint: String) {
    ENTRY("入门", "适合 0.5B Q4 级别"),
    BASIC("基础", "适合 0.5B–1.5B Q4"),
    MID("中等", "适合 1.5B Q4"),
    HIGH("较高", "可尝试 3B Q4"),
    FLAGSHIP("旗舰", "3B Q4 余量较充足");

    companion object {
        fun fromGflops(gflops: Double): CpuTier = when {
            gflops < 0.8 -> ENTRY
            gflops < 2.0 -> BASIC
            gflops < 4.5 -> MID
            gflops < 9.0 -> HIGH
            else -> FLAGSHIP
        }
    }
}

enum class Verdict(val label: String) {
    RUNNABLE("可以跑"),
    MARGINAL("勉强可跑"),
    NOT_RECOMMENDED("不建议跑")
}

data class RecommendationItem(
    val title: String,
    val value: String,
    val reason: String
)

data class Recommendation(
    val verdict: Verdict,
    val headline: String,
    val summary: String,
    val items: List<RecommendationItem>,
    val bottlenecks: List<String>
)

object Format {
    fun bytes(bytes: Long): String {
        if (bytes <= 0L) return "未知"
        val gib = bytes / 1073741824.0
        return if (gib >= 1.0) {
            String.format(Locale.US, "%.1f GB", gib)
        } else {
            String.format(Locale.US, "%.0f MB", bytes / 1048576.0)
        }
    }

    fun gb(bytes: Long): Double = bytes / 1073741824.0

    fun mhz(mhz: Int): String {
        if (mhz <= 0) return "未知"
        return String.format(Locale.US, "%.2f GHz", mhz / 1000.0)
    }

    fun decimal(value: Double, digits: Int = 2): String =
        String.format(Locale.US, "%.${digits}f", value)
}
