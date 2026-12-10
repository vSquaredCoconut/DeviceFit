package com.devicefit.app

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/**
 * 多线程浮点基准。固定做 16 次乘加/迭代，避免分配，结果写入 AtomicReference 防止被 JIT 消除。
 * 先单线程标定，再按目标时长推算迭代次数，保证低端机与旗舰机都能在 1–2 秒左右完成。
 */
class CpuBenchmark {

    suspend fun run(availableCores: Int): CpuBenchmarkResult = withContext(Dispatchers.Default) {
        val threads = availableCores.coerceIn(1, 8)
        val sink = AtomicReference(0f)

        // 预热，让 JIT 完成第一轮编译
        repeat(2) { sink.set(sink.get() + workload(400_000, 1.1f + it)) }

        var calibrationIterations = 1_000_000
        var calibrationNanos = measure(calibrationIterations, 2.2f, sink)
        if (calibrationNanos < 4_000_000L) {
            calibrationIterations = 8_000_000
            calibrationNanos = measure(calibrationIterations, 3.3f, sink)
        }
        val nsPerIteration =
            (calibrationNanos.toDouble() / calibrationIterations).coerceAtLeast(0.01)
        val singleGflops = OPS_PER_ITERATION / nsPerIteration
        val iterations =
            (1_200_000_000.0 / nsPerIteration).toInt().coerceIn(5_000_000, 150_000_000)

        val startLatch = CountDownLatch(1)
        val readyLatch = CountDownLatch(threads)
        val doneLatch = CountDownLatch(threads)
        val pool = Executors.newFixedThreadPool(threads)

        repeat(threads) { index ->
            pool.execute {
                try {
                    readyLatch.countDown()
                    startLatch.await()
                    val value = workload(iterations, 1.0f + index * 0.37f)
                    sink.set(sink.get() + value)
                } catch (_: Throwable) {
                    // 单个线程失败不阻断整体结果
                } finally {
                    doneLatch.countDown()
                }
            }
        }

        readyLatch.await(5, TimeUnit.SECONDS)
        val start = System.nanoTime()
        startLatch.countDown()
        doneLatch.await(90, TimeUnit.SECONDS)
        val elapsedNanos = (System.nanoTime() - start).coerceAtLeast(1L)
        pool.shutdownNow()

        val totalOps = threads.toDouble() * iterations * OPS_PER_ITERATION
        val gflops = totalOps / elapsedNanos
        CpuBenchmarkResult(
            threads = threads,
            iterationsPerThread = iterations,
            elapsedMs = elapsedNanos / 1_000_000,
            gflops = gflops,
            singleGflops = singleGflops,
            scaling = if (singleGflops > 0.0) gflops / singleGflops else 0.0,
            tier = CpuTier.fromGflops(gflops)
        )
    }

    private fun measure(
        iterations: Int,
        seed: Float,
        sink: AtomicReference<Float>
    ): Long {
        val start = System.nanoTime()
        sink.set(sink.get() + workload(iterations, seed))
        return (System.nanoTime() - start).coerceAtLeast(1L)
    }

    private fun workload(iterations: Int, seed: Float): Float {
        var a = seed
        var b = seed * 0.5f + 0.25f
        var c = seed * 1.5f - 0.75f
        var d = seed * 0.125f
        var i = 0
        while (i < iterations) {
            a = a * 1.000001f + 0.500001f
            b = b * 0.999999f - 0.250001f
            c = c * 1.000002f + 0.125001f
            d = d * 0.999998f - 0.0625001f
            a += b * 0.000001f
            b += c * 0.000001f
            c += d * 0.000001f
            d += a * 0.000001f
            i++
        }
        return a + b + c + d
    }

    private companion object {
        const val OPS_PER_ITERATION = 16.0
    }
}
