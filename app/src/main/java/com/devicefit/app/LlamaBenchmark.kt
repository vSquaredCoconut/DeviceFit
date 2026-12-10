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
 * 用 llama.cpp 的 CPU 后端做一次真实的 prompt 处理与解码测试。
 * 模型需要先复制到应用私有目录，再传绝对路径给 native 层。
 */
object LlamaBenchmark {

    const val PP_TOKENS = 128
    const val TG_TOKENS = 32
    const val ROUNDS = 3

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
}
