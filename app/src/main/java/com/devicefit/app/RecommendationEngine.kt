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
            bottlenecks += "未发现硬性短板；已做多轮跑分与内存采样，建议再观察长时间连续生成（>1000 token）的温度与降频。"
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

    // ---------------------------------------------------------------------
    // 以下为解析到真实 GGUF 文件后的评估路径
    // ---------------------------------------------------------------------

    private const val MB = 1024L * 1024
    private const val RUNTIME_RESERVE_BYTES = 300L * MB
    private const val KV_BUDGET_RATIO = 0.6

    /** 每 1K token 的 KV cache 字节数，KV 按 FP16 计算。 */
    fun kvBytesPer1kTokens(model: GgufModelInfo): Long = model.kvBytesPerToken() * 1024

    /** 推理线程数：0.5B 级别或小内存设备固定在 2 线程，其余最多 4 线程。 */
    fun threadsFor(profile: DeviceProfile, model: GgufModelInfo): Int {
        val totalGb = Format.gb(profile.totalRamBytes)
        return minOf(
            profile.performanceCores,
            if (totalGb < 3.5 || model.parameterCount <= 600_000_000L) 2 else 4,
            profile.cpuCores
        ).coerceAtLeast(if (profile.cpuCores >= 2) 2 else 1)
    }

    /**
     * 用可用内存的 60% 作为总预算，扣除权重与 300 MB 运行时开销后，按每 token 的 KV 开销
     * 反推最大上下文，按 256 对齐，并以文件声明的原生上下文为上限。0 表示连 512 都放不下。
     */
    fun maxContext(profile: DeviceProfile, model: GgufModelInfo): Int {
        val kvPerToken = model.kvBytesPerToken()
        if (kvPerToken <= 0L) return 0
        val budget = (profile.availableRamBytes * KV_BUDGET_RATIO).toLong() -
            model.weightBytes - RUNTIME_RESERVE_BYTES
        if (budget <= 0L) return 0
        val tokens = budget / kvPerToken
        val rounded = (tokens / 256) * 256
        return minOf(rounded, model.trainedContext.toLong()).toInt().coerceAtLeast(0)
    }

    fun evaluateForModel(
        profile: DeviceProfile,
        benchmark: CpuBenchmarkResult,
        model: GgufModelInfo
    ): Recommendation {
        val totalGb = Format.gb(profile.totalRamBytes)
        val availGb = Format.gb(profile.availableRamBytes)
        val gflops = benchmark.gflops
        val weightsGb = model.weightBytes / 1073741824.0
        val kvPerToken = model.kvBytesPerToken()
        val kvPer1kMb = kvBytesPer1kTokens(model) / MB.toDouble()
        val maxCtx = maxContext(profile, model)

        val threads = threadsFor(profile, model)

        val context = when {
            kvPerToken <= 0L -> minOf(2048, model.trainedContext)
            maxCtx > 0 -> maxCtx
            else -> 0
        }

        val remaining = profile.availableRamBytes - model.weightBytes
        val notRecommended = model.weightBytes > profile.availableRamBytes || !profile.is64Bit
        val marginal = !notRecommended && (
            context < 512 ||
                remaining < model.weightBytes / 5 ||
                remaining < 512L * MB
            )
        val verdict = when {
            notRecommended -> Verdict.NOT_RECOMMENDED
            marginal -> Verdict.MARGINAL
            else -> Verdict.RUNNABLE
        }

        val sizeText = Format.params(model.parameterCount)
        val headline = when (verdict) {
            Verdict.RUNNABLE -> "这个模型可以在这台手机上跑"
            Verdict.MARGINAL -> "能加载，但余量很紧"
            Verdict.NOT_RECOMMENDED -> "这个模型装不进这台手机"
        }
        val summary = when (verdict) {
            Verdict.RUNNABLE -> String.format(
                Locale.US,
                "按文件实测 %s %s，权重 %.1f GB，本机可用 %.1f GB；建议按下方参数启动，实际 token/s 仍需推理引擎实测。",
                sizeText, model.quantLabel, weightsGb, availGb
            )
            Verdict.MARGINAL -> String.format(
                Locale.US,
                "权重 %.1f GB 装入后仅剩 %.1f GB 给 KV 与运行时，可能需要把上下文压到 %d 以内，并接受偶发被系统回收。",
                weightsGb, remaining / 1073741824.0, minOf(context, 1024).coerceAtLeast(512)
            )
            Verdict.NOT_RECOMMENDED -> String.format(
                Locale.US,
                "权重 %.1f GB 已超出当前可用内存 %.1f GB，加载阶段就会被系统终止；请换更小的模型或更低比特量化。",
                weightsGb, availGb
            )
        }

        val scaleReason = String.format(
            Locale.US,
            "文件声明 %s（%s 架构），参数量 %s，权重占 %.2f GB（文件 %.2f GB）。以上为文件实测值，不再是档位近似。",
            sizeText, model.architecture, String.format(Locale.US, "%,d", model.parameterCount),
            weightsGb, model.fileSizeBytes / 1073741824.0
        )

        val usedPercent = if (profile.availableRamBytes > 0) {
            weightsGb / availGb * 100
        } else {
            0.0
        }
        val q8WeightGb = weightsGb * 2
        val q8Budget = profile.availableRamBytes * KV_BUDGET_RATIO -
            model.weightBytes * 2 - RUNTIME_RESERVE_BYTES
        val quantReason = when {
            // 文件本身就是 Q8/F16 这类高精度档：瓶颈在内存而不是精度，不能再建议「换 Q8」。
            isHighPrecisionQuant(model.quantLabel) -> String.format(
                Locale.US,
                "文件本身已是 %s，权重 %.2f GB，占当前可用内存 %.0f%%。若想换速度，可降到 Q4 级别：权重约减半、内存余量更宽裕，代价是精度下降。",
                model.quantLabel, weightsGb, usedPercent
            )
            q8Budget > 0.0 -> String.format(
                Locale.US,
                "文件为 %s，权重 %.2f GB，占当前可用内存 %.0f%%。当前余量仍容得下 Q8（权重约翻倍至 %.1f GB），想要更高精度可以换 Q8；追求速度则维持现状。",
                model.quantLabel, weightsGb, usedPercent, q8WeightGb
            )
            else -> String.format(
                Locale.US,
                "文件为 %s，权重 %.2f GB，占当前可用内存 %.0f%%。换 Q8 权重约翻倍至 %.1f GB，当前余量不足以支撑，因此建议维持低比特量化。",
                model.quantLabel, weightsGb, usedPercent, q8WeightGb
            )
        }

        val threadReason = if (profile.cpuMaxFreqMhz > 0) {
            String.format(
                Locale.US,
                "共 %d 个可用核，其中 %d 个性能核（最高 %s）。建议 %d 线程，把 1–2 个核留给系统与采样。",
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

        val contextReason = when {
            kvPerToken <= 0L -> "文件缺少层数 / 注意力头数 / 隐藏维度，无法精确估算 KV cache，暂按 2048 保守取值。"
            maxCtx <= 0 -> String.format(
                Locale.US,
                "按每 1K token 约 %.1f MB 的 KV 开销推算，可用内存连 512 上下文都放不下；需要降上下文或换更小模型。",
                kvPer1kMb
            )
            else -> String.format(
                Locale.US,
                "按 %d 层、%d 个 KV 头、head_dim %d 计算，每 1K token 的 KV cache 约 %.1f MB；可用内存的 60%% 扣掉权重与 300 MB 运行时后，本机最多约 %d 上下文（文件原生上限 %d）。",
                model.blockCount, model.headCountKv, model.headDim, kvPer1kMb, maxCtx, model.trainedContext
            )
        }

        val bottlenecks = mutableListOf<String>()
        if (model.weightBytes > profile.availableRamBytes) {
            bottlenecks += String.format(
                Locale.US,
                "权重 %.1f GB 高于当前可用内存 %.1f GB，mmap 之外的加载方式会直接 OOM。",
                weightsGb, availGb
            )
        }
        if (context in 1..511) {
            bottlenecks += "可用内存只够 512 以内上下文，长对话会频繁截断。"
        }
        if (!model.contextFromFile) {
            bottlenecks += "文件未声明 context_length，上下文上限按 2048 估算。"
        }
        if (!model.hasTensorStats) {
            bottlenecks += "存在未知张量类型，权重体积为近似值。"
        }
        if (gflops < 1.5) {
            bottlenecks += String.format(
                Locale.US,
                "CPU 多线程算力 %.1f GFLOPS（%s档），解码速度可能低于 3 token/s。",
                gflops, benchmark.tier.label
            )
        }
        if (!profile.gpu.vulkanSupported) {
            bottlenecks += "未检测到 Vulkan，只能 CPU 推理，发热与速度都会更受限。"
        }
        if (!profile.is64Bit) {
            bottlenecks += "仅 32 位 ABI，主流端侧推理引擎通常只提供 64 位库。"
        }
        if (bottlenecks.isEmpty()) {
            bottlenecks += "未发现硬性短板；已做多轮跑分与内存采样，建议再观察长时间连续生成（>1000 token）的温度与降频。"
        }

        return Recommendation(
            verdict = verdict,
            headline = headline,
            summary = summary,
            items = listOf(
                RecommendationItem("模型规模", sizeText, scaleReason),
                RecommendationItem("量化档位", model.quantLabel, quantReason),
                RecommendationItem("推理线程", "$threads 线程", threadReason),
                RecommendationItem(
                    "上下文长度",
                    if (context > 0) "$context 上下文" else "不足 512",
                    contextReason
                )
            ),
            bottlenecks = bottlenecks
        )
    }

    /**
     * Q8 / F16 / BF16 / F32 这类高精度文件的瓶颈是内存而非精度，
     * 文案里不应再出现「换 Q8 会翻倍」这种方向相反的提示。
     */
    private fun isHighPrecisionQuant(label: String): Boolean {
        val normalized = label.uppercase(Locale.US)
        return normalized.startsWith("Q8") ||
            normalized.startsWith("F16") ||
            normalized.startsWith("BF16") ||
            normalized.startsWith("F32") ||
            normalized.startsWith("F64") ||
            normalized == "I16" ||
            normalized == "I32"
    }

    /**
     * 用本机历史跑分回填「风险与瓶颈」：同一模型有实测记录时，
     * 把估算性的通用提示替换成本机实测速度与针对性建议。
     */
    fun withMeasured(
        recommendation: Recommendation,
        history: List<BenchmarkRecord>,
        modelLabel: String
    ): Recommendation {
        val measured = history.lastOrNull { it.modelLabel == modelLabel } ?: return recommendation
        val tg = measured.displayTg
        val speedHint = when {
            tg < 2.0 -> "低于 2 token/s，长回答会明显慢于阅读速度，建议压缩上下文或换更低比特量化。"
            tg < 5.0 -> "可支撑短问答；连续长对话会逐渐变慢，建议控制单次上下文长度。"
            else -> "日常问答与多轮对话可用，继续观察长时间生成后的温度与降频。"
        }
        val ctxText = measured.ctxSize?.let { " · $it 上下文" } ?: ""
        val line = String.format(
            Locale.US,
            "本机实测生成 %.1f token/s（%s%s，%d 线程）；%s",
            tg, measured.modelLabel, ctxText, measured.threads, speedHint
        )
        val kept = recommendation.bottlenecks.filterNot {
            it.startsWith("未发现硬性短板") || it.startsWith("本机实测生成")
        }
        return recommendation.copy(bottlenecks = kept + line)
    }
}
