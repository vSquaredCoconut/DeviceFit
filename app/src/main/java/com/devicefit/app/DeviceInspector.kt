package com.devicefit.app

import android.app.ActivityManager
import android.content.Context
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLSurface
import android.opengl.GLES20
import android.os.Build
import android.os.Environment
import android.os.StatFs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale
import kotlin.math.roundToInt

/**
 * 读取本机硬件与系统信息。全部为只读查询，不需要任何运行时权限。
 */
class DeviceInspector(private val context: Context) {

    suspend fun inspect(): DeviceProfile = withContext(Dispatchers.Default) {
        val memory = runCatching { readMemory() }.getOrDefault(MemorySnapshot(0L, 0L, false))
        val cpu = runCatching { readCpu() }.getOrDefault(CpuSnapshot(1, 1, 0, "主频未知", "未知", 1))
        val gpu = runCatching { readGpu() }.getOrDefault(
            GpuInfo("未知", "未知", "未知", false, null, null)
        )
        val storage = runCatching { readStorage() }.getOrDefault(StorageSnapshot(0L, 0L))

        DeviceProfile(
            manufacturer = Build.MANUFACTURER.trim().ifEmpty { "未知厂商" },
            model = Build.MODEL.trim().ifEmpty { "未知型号" },
            device = Build.DEVICE,
            soc = readSoc(),
            hardware = Build.HARDWARE,
            board = Build.BOARD,
            androidRelease = Build.VERSION.RELEASE.ifBlank { "未知" },
            sdkInt = Build.VERSION.SDK_INT,
            abis = Build.SUPPORTED_ABIS.toList(),
            is64Bit = Build.SUPPORTED_64_BIT_ABIS.isNotEmpty(),
            totalRamBytes = memory.total,
            availableRamBytes = memory.available,
            isLowRamDevice = memory.lowRam,
            cpuCores = cpu.cores,
            cpuPhysicalCores = cpu.physicalCores,
            cpuMaxFreqMhz = cpu.maxFreqMhz,
            cpuClusterLabel = cpu.clusterLabel,
            cpuHardware = cpu.hardware,
            performanceCores = cpu.performanceCores,
            gpu = gpu,
            storageTotalBytes = storage.total,
            storageAvailableBytes = storage.available,
            checkedAt = System.currentTimeMillis()
        )
    }

    private data class MemorySnapshot(val total: Long, val available: Long, val lowRam: Boolean)
    private data class CpuSnapshot(
        val cores: Int,
        val physicalCores: Int,
        val maxFreqMhz: Int,
        val clusterLabel: String,
        val hardware: String,
        val performanceCores: Int
    )
    private data class StorageSnapshot(val total: Long, val available: Long)
    private data class EglInfo(val renderer: String?, val vendor: String?, val glVersion: String?)

    private fun readMemory(): MemorySnapshot {
        val activityManager = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val info = ActivityManager.MemoryInfo()
        activityManager.getMemoryInfo(info)
        var total = info.totalMem
        var available = info.availMem

        if (total <= 0L) {
            val memInfo = File("/proc/meminfo").readTextOrNull()
            if (memInfo != null) {
                total = parseMemInfoKb(memInfo, "MemTotal") * 1024L
                available = parseMemInfoKb(memInfo, "MemAvailable") * 1024L
            }
        }
        return MemorySnapshot(total, available, activityManager.isLowRamDevice)
    }

    private fun parseMemInfoKb(text: String, key: String): Long =
        text.lineSequence()
            .firstOrNull { it.startsWith("$key:") }
            ?.substringAfter(':')
            ?.trim()
            ?.split(Regex("\\s+"))
            ?.firstOrNull()
            ?.toLongOrNull() ?: 0L

    private fun readCpu(): CpuSnapshot {
        val usableCores = Runtime.getRuntime().availableProcessors().coerceAtLeast(1)
        val coreDirs = File("/sys/devices/system/cpu")
            .listFiles { file -> file.isDirectory && Regex("^cpu[0-9]+$").matches(file.name) }
            ?.sortedBy { it.name.removePrefix("cpu").toIntOrNull() ?: Int.MAX_VALUE }
            ?: emptyList()

        val freqs = coreDirs.mapNotNull { readMaxFreqMhz(it) }.filter { it > 0 }
        val maxFreq = freqs.maxOrNull() ?: 0
        val performanceCores = if (freqs.isEmpty()) {
            usableCores.coerceAtMost(4)
        } else {
            freqs.count { it >= maxFreq * 0.75 }.coerceAtLeast(1)
        }
        return CpuSnapshot(
            cores = usableCores,
            physicalCores = coreDirs.size.coerceAtLeast(usableCores),
            maxFreqMhz = maxFreq,
            clusterLabel = buildClusterLabel(freqs),
            hardware = readCpuInfoField("Hardware")
                ?: readCpuInfoField("model name")
                ?: Build.HARDWARE,
            performanceCores = performanceCores
        )
    }

    private fun readMaxFreqMhz(coreDir: File): Int? {
        val khz = File(coreDir, "cpufreq/cpuinfo_max_freq").readTextOrNull()?.toLongOrNull()
            ?: File(coreDir, "cpufreq/scaling_max_freq").readTextOrNull()?.toLongOrNull()
        val mhz = khz?.takeIf { it > 0 }?.let { (it / 1000.0).roundToInt() } ?: return null
        return mhz.takeIf { it > 0 }
    }

    private fun buildClusterLabel(freqs: List<Int>): String {
        if (freqs.isEmpty()) return "主频未知"
        return freqs.groupBy { ((it + 50) / 100) * 100 }
            .entries
            .sortedByDescending { it.key }
            .joinToString(" + ") { (mhz, cores) ->
                val label = if (mhz >= 1000) {
                    String.format(Locale.US, "%.2f GHz", mhz / 1000.0)
                } else {
                    "$mhz MHz"
                }
                "${cores.size}×$label"
            }
    }

    private fun readCpuInfoField(key: String): String? {
        val text = File("/proc/cpuinfo").readTextOrNull() ?: return null
        return text.lineSequence()
            .firstOrNull { it.startsWith("$key") }
            ?.substringAfter(':')
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
    }

    private fun readGpu(): GpuInfo {
        val egl = queryEgl()
        val glesVersion = egl.glVersion?.let { raw ->
            Regex("OpenGL ES\\s+([0-9.]+)").find(raw)?.groupValues?.getOrNull(1) ?: raw
        } ?: readGlesVersion()
        val vulkan = readVulkan()
        return GpuInfo(
            renderer = egl.renderer ?: "未知",
            vendor = egl.vendor ?: "未知",
            glesVersion = glesVersion,
            vulkanSupported = vulkan.supported,
            vulkanVersion = vulkan.version,
            vulkanLevel = vulkan.level
        )
    }

    private fun queryEgl(): EglInfo {
        var display = EGL14.EGL_NO_DISPLAY
        var surface = EGL14.EGL_NO_SURFACE
        var context = EGL14.EGL_NO_CONTEXT
        try {
            display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
            if (display == EGL14.EGL_NO_DISPLAY) return EglInfo(null, null, null)

            val version = IntArray(2)
            if (!EGL14.eglInitialize(display, version, 0, version, 1)) {
                return EglInfo(null, null, null)
            }

            val configAttribs = intArrayOf(
                EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
                EGL14.EGL_SURFACE_TYPE, EGL14.EGL_PBUFFER_BIT,
                EGL14.EGL_RED_SIZE, 8,
                EGL14.EGL_GREEN_SIZE, 8,
                EGL14.EGL_BLUE_SIZE, 8,
                EGL14.EGL_NONE
            )
            val configs = arrayOfNulls<EGLConfig>(1)
            val configCount = IntArray(1)
            if (!EGL14.eglChooseConfig(display, configAttribs, 0, configs, 0, 1, configCount, 0) ||
                configCount[0] == 0
            ) {
                return EglInfo(null, null, null)
            }
            val config = configs[0] ?: return EglInfo(null, null, null)

            context = EGL14.eglCreateContext(
                display,
                config,
                EGL14.EGL_NO_CONTEXT,
                intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE),
                0
            )
            if (context == null || context == EGL14.EGL_NO_CONTEXT) {
                return EglInfo(null, null, null)
            }

            surface = EGL14.eglCreatePbufferSurface(
                display,
                config,
                intArrayOf(EGL14.EGL_WIDTH, 1, EGL14.EGL_HEIGHT, 1, EGL14.EGL_NONE),
                0
            )
            if (surface == null || surface == EGL14.EGL_NO_SURFACE) {
                return EglInfo(null, null, null)
            }
            if (!EGL14.eglMakeCurrent(display, surface, surface, context)) {
                return EglInfo(null, null, null)
            }

            return EglInfo(
                renderer = GLES20.glGetString(GLES20.GL_RENDERER)?.trim(),
                vendor = GLES20.glGetString(GLES20.GL_VENDOR)?.trim(),
                glVersion = GLES20.glGetString(GLES20.GL_VERSION)?.trim()
            )
        } catch (_: Throwable) {
            return EglInfo(null, null, null)
        } finally {
            try {
                if (display != EGL14.EGL_NO_DISPLAY) {
                    EGL14.eglMakeCurrent(
                        display,
                        EGL14.EGL_NO_SURFACE,
                        EGL14.EGL_NO_SURFACE,
                        EGL14.EGL_NO_CONTEXT
                    )
                    if (surface != EGL14.EGL_NO_SURFACE) {
                        EGL14.eglDestroySurface(display, surface)
                    }
                    if (context != EGL14.EGL_NO_CONTEXT) {
                        EGL14.eglDestroyContext(display, context)
                    }
                    EGL14.eglTerminate(display)
                }
            } catch (_: Throwable) {
                // 清理失败不影响体检结果
            }
        }
    }

    private fun readGlesVersion(): String {
        return try {
            val activityManager =
                context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
            val version = activityManager.deviceConfigurationInfo.reqGlEsVersion
            if (version > 0) "${version shr 16}.${version and 0xffff}" else "未知"
        } catch (_: Throwable) {
            "未知"
        }
    }

    private data class VulkanSnapshot(
        val supported: Boolean,
        val version: String?,
        val level: Int?
    )

    private fun readVulkan(): VulkanSnapshot {
        val packageManager = context.packageManager
        var versionValue = 0
        var levelValue = 0
        try {
            packageManager.systemAvailableFeatures?.forEach { feature ->
                when (feature.name) {
                    "android.hardware.vulkan.version" -> versionValue = feature.version
                    "android.hardware.vulkan.level" -> levelValue = feature.version
                }
            }
        } catch (_: Throwable) {
            // 某些 ROM 不返回 feature 列表
        }
        val supported = versionValue > 0 ||
            packageManager.hasSystemFeature("android.hardware.vulkan.version")
        val versionText = when {
            versionValue > 0 -> {
                val major = versionValue ushr 22
                val minor = (versionValue shr 12) and 0x3ff
                "$major.$minor"
            }
            supported -> "支持"
            else -> null
        }
        return VulkanSnapshot(
            supported = supported,
            version = versionText,
            level = levelValue.takeIf { it > 0 }
        )
    }

    private fun readStorage(): StorageSnapshot {
        val statFs = StatFs(Environment.getDataDirectory().absolutePath)
        return StorageSnapshot(statFs.totalBytes, statFs.availableBytes)
    }

    private fun readSoc(): String {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            if (Build.SOC_MODEL.isNotBlank() && !Build.SOC_MODEL.equals("unknown", true)) {
                return Build.SOC_MODEL
            }
        }
        return Build.HARDWARE
    }

    private fun File.readTextOrNull(): String? = try {
        if (canRead()) readText().trim() else null
    } catch (_: Throwable) {
        null
    }
}
