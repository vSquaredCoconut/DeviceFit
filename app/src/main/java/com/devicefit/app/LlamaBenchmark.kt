package com.devicefit.app

import java.io.IOException
import kotlin.math.sqrt

data class BenchRound(
    val index: Int,
    val ppTokPerSec: Double,
    val tgTokPerSec: Double,
    val ttftMs: Double
)

/**
 * 一次多轮跑分的结果。模型只加载一次，之后连续跑 [rounds.size] 轮，
 * 每轮独立重建推理上下文，用来观察热态下速度是否稳定。
 */
data class LlamaBenchResult(
    val rounds: List<BenchRound>,
    val threads: Int,
    val ppTokens: Int,
    val tgTokens: Int,
    val loadMs: Double,
    val rssBaselineMb: Double? = null,
    val rssPeakMb: Double? = null,
    val tempBaselineC: Double? = null,
    val tempPeakC: Double? = null
) {
    val ppTokPerSec: Double get() = ppMean
    val tgTokPerSec: Double get() = tgMean
    val ttftMs: Double get() = ttftMean

    val ppMean: Double get() = mean { it.ppTokPerSec }
    val tgMean: Double get() = mean { it.tgTokPerSec }
    val ttftMean: Double get() = mean { it.ttftMs }

    val tgStd: Double get() = std { it.tgTokPerSec }
    val ppStd: Double get() = std { it.ppTokPerSec }
    val ttftStd: Double get() = std { it.ttftMs }

    val tgFirst: Double? get() = rounds.firstOrNull()?.tgTokPerSec
    val tgLast: Double? get() = rounds.lastOrNull()?.tgTokPerSec

    /** 末轮相对首轮的降幅百分比，正数表示变慢。 */
    val tgDropPct: Double?
        get() {
            val first = tgFirst ?: return null
            val last = tgLast ?: return null
            if (first <= 0.0) return null
            return (first - last) / first * 100.0
        }

    val rssDeltaMb: Double?
        get() = if (rssBaselineMb != null && rssPeakMb != null) {
            rssPeakMb - rssBaselineMb
        } else null

    val tempDeltaC: Double?
        get() = if (tempBaselineC != null && tempPeakC != null) {
            tempPeakC - tempBaselineC
        } else null

    private fun mean(selector: (BenchRound) -> Double): Double =
        if (rounds.isEmpty()) 0.0 else rounds.sumOf(selector) / rounds.size

    private fun std(selector: (BenchRound) -> Double): Double {
        if (rounds.size < 2) return 0.0
        val m = mean(selector)
        val variance = rounds.sumOf {
            val d = selector(it) - m
            d * d
        } / rounds.size
        return sqrt(variance)
    }
}

/**
 * 长序列压力测试结果：固定上下文下连续生成较长序列，观察分段速度与内存走势。
 * RSS 采样来自 native 层读取的 /proc/self/status。
 */
data class LongRunResult(
    val loadMs: Double,
    val ctxSize: Int,
    val ppTokens: Int,
    val genTokens: Int,
    val ttftMs: Double,
    val ppTokPerSec: Double,
    val tgTokPerSec: Double,
    val chunkTps: List<Double>,
    val rssSamplesMb: List<Double?>,
    val tempBaselineC: Double? = null,
    val tempPeakC: Double? = null
) {
    val chunkFirst: Double? get() = chunkTps.firstOrNull()
    val chunkLast: Double? get() = chunkTps.lastOrNull()

    /** 末段相对首段的降幅百分比，正数表示变慢。 */
    val chunkDropPct: Double?
        get() {
            val first = chunkFirst ?: return null
            val last = chunkLast ?: return null
            if (first <= 0.0) return null
            return (first - last) / first * 100.0
        }

    val rssStartMb: Double? get() = rssSamplesMb.firstOrNull()
    val rssEndMb: Double? get() = rssSamplesMb.lastOrNull()
    val rssPeakMb: Double? get() = rssSamplesMb.filterNotNull().maxOrNull()

    val rssDeltaMb: Double?
        get() {
            val start = rssStartMb ?: return null
            val end = rssEndMb ?: return null
            return end - start
        }

    val tempDeltaC: Double?
        get() = if (tempBaselineC != null && tempPeakC != null) {
            tempPeakC - tempBaselineC
        } else null
}

/**
 * 用 llama.cpp 的 CPU 后端做一次真实的 prompt 处理与解码测试。
 * 模型需要先复制到应用私有目录，再传绝对路径给 native 层。
 */
object LlamaBenchmark {

    const val PP_TOKENS = 128
    const val TG_TOKENS = 32
    const val ROUNDS = 3

    const val LONG_CTX = 2048
    const val LONG_GEN_TOKENS = 256

    init {
        System.loadLibrary("devicefit_llama")
    }

    private external fun nativeBenchmark(
        path: String,
        threads: Int,
        ppTokens: Int,
        tgTokens: Int,
        rounds: Int
    ): DoubleArray?

    private external fun nativeLongRun(
        path: String,
        threads: Int,
        ctxSize: Int,
        ppTokens: Int,
        genTokens: Int
    ): DoubleArray?

    fun run(path: String, threads: Int): LlamaBenchResult {
        val values = nativeBenchmark(
            path,
            threads.coerceIn(1, 8),
            PP_TOKENS,
            TG_TOKENS,
            ROUNDS
        ) ?: throw IOException("llama.cpp 没有返回跑分结果")
        if (values.size < 5 || values[0] < 0.0) {
            throw IOException("llama.cpp 跑分结果无效")
        }
        val loadMs = values[0]
        val n = values[1].toInt().coerceAtLeast(1)
        val expected = 2 + n * 3
        if (values.size < expected) {
            throw IOException("llama.cpp 跑分结果长度不足")
        }
        val rounds = ArrayList<BenchRound>(n)
        for (i in 0 until n) {
            val base = 2 + i * 3
            rounds.add(
                BenchRound(
                    index = i + 1,
                    ppTokPerSec = values[base].coerceAtLeast(0.0),
                    tgTokPerSec = values[base + 1].coerceAtLeast(0.0),
                    ttftMs = values[base + 2].coerceAtLeast(0.0)
                )
            )
        }
        return LlamaBenchResult(
            rounds = rounds,
            threads = threads.coerceIn(1, 8),
            ppTokens = PP_TOKENS,
            tgTokens = TG_TOKENS,
            loadMs = loadMs
        )
    }

    fun runLong(path: String, threads: Int): LongRunResult {
        val values = nativeLongRun(
            path,
            threads.coerceIn(1, 8),
            LONG_CTX,
            PP_TOKENS,
            LONG_GEN_TOKENS
        ) ?: throw IOException("llama.cpp 没有返回长序列结果")
        if (values.size < 10) {
            throw IOException("llama.cpp 长序列结果无效")
        }
        val loadMs = values[0]
        val ctxSize = values[1].toInt()
        val ppTokens = values[2].toInt()
        val genTokens = values[3].toInt()
        val ttftMs = values[4].coerceAtLeast(0.0)
        val ppTokPerSec = values[5].coerceAtLeast(0.0)
        val tgTokPerSec = values[6].coerceAtLeast(0.0)
        val nChunks = values[7].toInt().coerceAtLeast(0)
        val nSamples = values[8].toInt().coerceAtLeast(0)
        val expected = 9 + nChunks + nSamples
        if (values.size < expected) {
            throw IOException("llama.cpp 长序列结果长度不足")
        }
        val chunkTps = ArrayList<Double>(nChunks)
        for (i in 0 until nChunks) {
            chunkTps.add(values[9 + i].coerceAtLeast(0.0))
        }
        val rss = ArrayList<Double?>(nSamples)
        for (i in 0 until nSamples) {
            val v = values[9 + nChunks + i]
            rss.add(if (v > 0.0) v else null)
        }
        return LongRunResult(
            loadMs = loadMs,
            ctxSize = ctxSize,
            ppTokens = ppTokens,
            genTokens = genTokens,
            ttftMs = ttftMs,
            ppTokPerSec = ppTokPerSec,
            tgTokPerSec = tgTokPerSec,
            chunkTps = chunkTps,
            rssSamplesMb = rss
        )
    }
}
