package com.devicefit.app

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 长序列记录必须用长跑的 TG 展示，不能回落到短跑分速度。
 * v0.8 的历史列表把两路速度混用，这一行会自相矛盾。
 */
class BenchmarkRecordTest {

    @Test
    fun longRunRecordPrefersLongRunThroughput() {
        val record = BenchmarkRecord(
            timestamp = 1L,
            device = "Test Device",
            modelLabel = "m.gguf",
            quant = "Q4_K_M",
            threads = 4,
            tgTokPerSec = 21.5,
            ppTokPerSec = 80.0,
            ttftMs = 300.0,
            longTgTokPerSec = 7.5,
            ctxSize = 2048
        )
        assertEquals(7.5, record.displayTg, 1e-9)
    }

    @Test
    fun shortRunRecordFallsBackToShortThroughput() {
        val record = BenchmarkRecord(
            timestamp = 2L,
            device = "Test Device",
            modelLabel = "m.gguf",
            quant = "Q4_K_M",
            threads = 4,
            tgTokPerSec = 21.5,
            ppTokPerSec = 80.0,
            ttftMs = 300.0
        )
        assertEquals(21.5, record.displayTg, 1e-9)
    }
}
