package com.devicefit.app

import java.io.IOException

data class LlamaBenchResult(
    val ppTokPerSec: Double,
    val tgTokPerSec: Double,
    val ttftMs: Double,
    val loadMs: Double,
    val threads: Int,
    val ppTokens: Int,
    val tgTokens: Int
)

/**
 * 用 llama.cpp 的 CPU 后端做一次真实的 prompt 处理与解码测试。
 * 模型需要先复制到应用私有目录，再传绝对路径给 native 层。
 */
object LlamaBenchmark {

    const val PP_TOKENS = 128
    const val TG_TOKENS = 32

    init {
        System.loadLibrary("devicefit_llama")
    }

    private external fun nativeBenchmark(
        path: String,
        threads: Int,
        ppTokens: Int,
        tgTokens: Int
    ): DoubleArray?

    fun run(path: String, threads: Int): LlamaBenchResult {
        val values = nativeBenchmark(
            path,
            threads.coerceIn(1, 8),
            PP_TOKENS,
            TG_TOKENS
        ) ?: throw IOException("llama.cpp 没有返回跑分结果")
        if (values.size < 4 || values[0] < 0.0) {
            throw IOException("llama.cpp 跑分结果无效")
        }
        return LlamaBenchResult(
            ppTokPerSec = values[0],
            tgTokPerSec = values[1],
            ttftMs = values[2],
            loadMs = values[3],
            threads = threads.coerceIn(1, 8),
            ppTokens = PP_TOKENS,
            tgTokens = TG_TOKENS
        )
    }
}
