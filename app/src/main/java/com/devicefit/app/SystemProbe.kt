package com.devicefit.app

import java.io.File

data class SystemSample(
    val rssMb: Double?,
    val tempC: Double?
)

/**
 * 轻量采集当前进程的内存驻留量（RSS）与设备最高温度。
 * 只读系统暴露的普通文件，不申请任何权限；读不到就返回 null。
 */
object SystemProbe {

    fun sample(): SystemSample = SystemSample(
        rssMb = readRssMb(),
        tempC = readMaxTempC()
    )

    /** 从 /proc/self/status 读取 VmRSS（单位 kB），换算为 MB。 */
    private fun readRssMb(): Double? {
        return try {
            val file = File("/proc/self/status")
            if (!file.canRead()) return null
            file.useLines { lines ->
                for (line in lines) {
                    if (line.startsWith("VmRSS:")) {
                        val kb = line.substringAfter(":").trim().substringBefore(" ").toDoubleOrNull()
                        return@useLines kb?.div(1024.0)
                    }
                }
                null
            }
        } catch (_: Throwable) {
            null
        }
    }

    /**
     * 遍历 /sys/class/thermal 下各 thermal_zone 的 temp 文件，取最高温度作为近似热点温度。
     * 多数设备以毫摄氏度上报（值大于 200），少数以摄氏度上报。
     */
    private fun readMaxTempC(): Double? {
        var max: Double? = null
        try {
            val base = File("/sys/class/thermal")
            if (!base.isDirectory) return null
            base.listFiles { f -> f.name.startsWith("thermal_zone") }?.forEach { zone ->
                val tempFile = File(zone, "temp")
                if (!tempFile.canRead()) return@forEach
                val raw = tempFile.readText().trim().toDoubleOrNull() ?: return@forEach
                val celsius = if (raw > 200.0) raw / 1000.0 else raw
                if (celsius in 0.0..200.0) {
                    if (max == null || celsius > max!!) max = celsius
                }
            }
        } catch (_: Throwable) {
            return null
        }
        return max
    }
}
