package com.devicefit.app

import java.util.Locale

/**
 * 根据实测硬件与基准结果给出可跑配置。每条建议都带「依据」，便于截图与人工复核。
 * 权重体积为 Q4/Q8 的常见近似值，KV cache 按典型层数/隐藏维度做量级估算，不替代真实模型测量。
 */
object RecommendationEngine {

    private data class ScaleSpec(
        val name: String,
        val q4Gb: Double,
        val q8Gb: Double,
        val kvMbPer1k: Int
    )

    private val spec05B = ScaleSpec("0.5B", 0.35, 0.60, 20)
    private val spec15B = ScaleSpec("1.5B", 1.00, 1.75, 64)
    private val spec3B = ScaleSpec("3B", 2.00, 3.50, 128)

    fun evaluate(profile: DeviceProfile, benchmark: CpuBenchmarkResult): Recommendation {
        val totalGb = Format.gb(profile.totalRamBytes)
        val availGb = Format.gb(profile.availableRamBytes)
        val gflops = benchmark.gflops

        val canRun3B = totalGb >= 7.5 && availGb >= 2.5 && gflops >= 3.0
        val canRun15B = totalGb >= 3.5 && availGb >= 1.0 && gflops >= 1.0
        val spec = when {
            canRun3B -> spec3B
            canRun15B -> spec15B
            else -> spec05B
        }

        val scaleReason = when (spec.name) {
            "3B" -> String.format(
                Locale.US,
                "总内存 %.1f GB、可用 %.1f GB，多线程实测 %.1f GFLOPS；3B Q4 权重约 2.0 GB，加上运行时与 KV 预留约 1 GB，总预算约 3 GB，本机满足。",
                totalGb, availGb, gflops
            )
            "1.5B" -> String.format(
                Locale.US,
                "3B Q4 需要约 2.5 GB 可用内存且算力 ≥3 GFLOPS；本机可用 %.1f GB、算力 %.1f GFLOPS，直接上 3B 风险高。1.5B Q4 权重约 1.0 GB，余量更稳。",
                availGb, gflops
            )
            else -> String.format(
                Locale.US,
                "总内存 %.1f GB、可用 %.1f GB、多线程算力 %.1f GFLOPS，未达到 1.5B 的稳妥门槛（≥3.5 GB 总内存、≥1 GB 可用、≥1 GFLOPS）；0.5B Q4 权重约 0.35 GB，优先保证能跑起来。",
                totalGb, availGb, gflops
            )
        }

        val q8Allowed = totalGb >= 12.0 && availGb >= 5.0 && gflops >= 5.0
        val quantization = if (q8Allowed) "Q8" else "Q4"
        val quantReason = if (q8Allowed) {
            String.format(
                Locale.US,
                "总内存 %.1f GB、可用 %.1f GB，%s Q8 权重约 %.1f GB，装入后仍留约 %.1f GB；算力 %.1f GFLOPS 也能承受更大计算量，精度更好。若追求速度可换回 Q4。",
                totalGb, availGb, spec.name, spec.q8Gb,
                (availGb - spec.q8Gb - 0.8).coerceAtLeast(0.0), gflops
            )
        } else {
            String.format(
                Locale.US,
                "Q4 权重约 %.1f GB，约为 Q8（%.1f GB）的一半；当前可用 %.1f GB，上 Q8 会把内存余量压到 %.1f GB 以下，容易触发系统回收，因此推荐 Q4。",
                spec.q4Gb, spec.q8Gb, availGb, (availGb - spec.q8Gb).coerceAtLeast(0.0)
            )
        }

        val threadCap = when {
            totalGb < 3.5 -> 2
            spec.name == "0.5B" -> 2
            else -> 4
        }
        val threadFloor = if (profile.cpuCores >= 2) 2 else 1
        val threads = minOf(profile.performanceCores, threadCap, profile.cpuCores)
            .coerceAtLeast(threadFloor)
        val threadReason = if (profile.cpuMaxFreqMhz > 0) {
            String.format(
                Locale.US,
                "共 %d 个可用核，其中 %d 个性能核（最高 %s）。建议 %d 线程，把 1–2 个核留给系统与采样；线程再多会被小核同步拖慢。",
                profile.cpuCores, profile.performanceCores,
                Format.mhz(profile.cpuMaxFreqMhz), threads
            )
        } else {
            String.format(
                Locale.US,
                "未读取到主频，按 %d 个可用核保守取 %d 线程；可先试 %d 线程，再逐步增加观察 token/s。",
                profile.cpuCores, threads, threads
            )
        }

        val context = when {
            totalGb >= 12.0 -> 8192
            totalGb >= 6.0 -> 4096
            totalGb >= 3.5 -> 2048
            else -> 1024
        }
        val kvMb = spec.kvMbPer1k * context / 1024
        val contextReason = String.format(
            Locale.US,
            "%d 上下文下，%s 的 KV cache 粗估约 %d MB（按层数/隐藏维度量级估算）；当前可用 %.1f GB，可容纳。若长文对话卡顿，优先降到 %d。",
            context, spec.name, kvMb, availGb, maxOf(1024, context / 2)
        )

        val lowStorage = profile.storageAvailableBytes < 700L * 1024 * 1024
        val notRecommended = totalGb < 2.8 || gflops < 0.7 || !profile.is64Bit || lowStorage
        val marginal = !notRecommended &&
            (totalGb < 5.0 || gflops < 2.0 || availGb < 0.9)
        val verdict = when {
            notRecommended -> Verdict.NOT_RECOMMENDED
            marginal -> Verdict.MARGINAL
            else -> Verdict.RUNNABLE
        }

        val headline = when (verdict) {
            Verdict.RUNNABLE -> "这台手机可以跑端侧大模型"
            Verdict.MARGINAL -> "能跑，但要降低预期"
            Verdict.NOT_RECOMMENDED -> "不建议在这台手机上跑模型"
        }
        val summary = when (verdict) {
            Verdict.RUNNABLE -> String.format(
                Locale.US,
                "本机可运行 %s %s，建议直接按下方参数启动；实际 token/s 仍需以推理引擎实测为准。",
                spec.name, quantization
            )
            Verdict.MARGINAL -> String.format(
                Locale.US,
                "本机可以尝试 %s %s，但内存或算力余量有限；建议关闭后台应用后再试，并留意系统是否杀进程。",
                spec.name, quantization
            )
            Verdict.NOT_RECOMMENDED -> "硬件低于端侧大模型的基本门槛；若必须尝试，仅建议 0.5B Q4 + 2 线程 + 1024 上下文，并接受随时失败。"
        }

        val bottlenecks = mutableListOf<String>()
        if (availGb < spec.q4Gb * 1.5) {
            bottlenecks += String.format(
                Locale.US,
                "当前可用内存 %.1f GB，而 %s Q4 权重约 %.1f GB，留给运行时与系统缓存的余量不足 1.5 倍。",
                availGb, spec.name, spec.q4Gb
            )
        }
        if (gflops < 1.5) {
            bottlenecks += String.format(
                Locale.US,
                "CPU 多线程算力 %.1f GFLOPS（%s档），长回答的解码速度可能低于 3 token/s。",
                gflops, benchmark.tier.label
            )
        }
        if (!profile.gpu.vulkanSupported) {
            bottlenecks += "未检测到 Vulkan，GPU 后端不可用，需要回退 CPU 推理，发热与速度都会更受限。"
        }
        if (!profile.is64Bit) {
            bottlenecks += "仅 32 位 ABI，主流端侧推理引擎（含 MNN）通常只提供 64 位库。"
        }
        if (lowStorage) {
            bottlenecks += "可用存储低于 700 MB，连 0.5B Q4 模型加运行时临时空间都不宽裕。"
        }
        if (profile.cpuCores <= 2) {
            bottlenecks += String.format(
                Locale.US,
                "仅 %d 个可用 CPU 核心，并行能力有限，建议只开 %d 线程。",
                profile.cpuCores, threads
            )
        }
        if (profile.isLowRamDevice) {
            bottlenecks += "系统将该机标记为低内存设备（low-RAM），后台进程更容易被回收。"
        }
        if (bottlenecks.isEmpty()) {
            bottlenecks += "未发现硬性短板；建议实测首 token 延迟，以及连续对话 10 轮后的内存变化。"
        }

        return Recommendation(
            verdict = verdict,
            headline = headline,
            summary = summary,
            items = listOf(
                RecommendationItem("模型规模", spec.name, scaleReason),
                RecommendationItem("量化档位", quantization, quantReason),
                RecommendationItem("推理线程", "$threads 线程", threadReason),
                RecommendationItem("上下文长度", "$context 上下文", contextReason)
            ),
            bottlenecks = bottlenecks
        )
    }
}
