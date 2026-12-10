package com.devicefit.app

import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.nio.charset.StandardCharsets

/**
 * GGUF 头解析：只读取文件头部与张量目录，不加载权重数据。
 *
 * 格式参考 ggml 的 GGUF v2/v3 规范：
 * magic(u32) + version(u32) + tensor_count(u64) + kv_count(u64)
 * + { key, value_type, value } × kv_count
 * + { name, n_dims, dims[], type, offset } × tensor_count
 * + 对齐填充 + 张量数据。
 */
object GgufParser {

    private const val MAGIC_GGUF = 0x46554747L
    private const val MAX_STRING_BYTES = 64L * 1024 * 1024
    private const val MAX_ENTRIES = 1_000_000L

    private const val TYPE_UINT8 = 0
    private const val TYPE_INT8 = 1
    private const val TYPE_UINT16 = 2
    private const val TYPE_INT16 = 3
    private const val TYPE_UINT32 = 4
    private const val TYPE_INT32 = 5
    private const val TYPE_FLOAT32 = 6
    private const val TYPE_BOOL = 7
    private const val TYPE_STRING = 8
    private const val TYPE_ARRAY = 9
    private const val TYPE_UINT64 = 10
    private const val TYPE_INT64 = 11
    private const val TYPE_FLOAT64 = 12

    /** 每个 GGML 张量类型的 (块内元素数, 每块字节数)；null 表示未知类型。 */
    private val blockLayout: Map<Int, Pair<Int, Int>> = mapOf(
        0 to (1 to 4),     // F32
        1 to (1 to 2),     // F16
        2 to (32 to 18),   // Q4_0
        3 to (32 to 20),   // Q4_1
        6 to (32 to 22),   // Q5_0
        7 to (32 to 24),   // Q5_1
        8 to (32 to 34),   // Q8_0
        9 to (32 to 36),   // Q8_1
        10 to (256 to 84),   // Q2_K
        11 to (256 to 110),  // Q3_K
        12 to (256 to 144),  // Q4_K
        13 to (256 to 176),  // Q5_K
        14 to (256 to 210),  // Q6_K
        15 to (256 to 292),  // Q8_K
        16 to (256 to 66),   // IQ2_XXS
        17 to (256 to 74),   // IQ2_XS
        18 to (256 to 98),   // IQ3_XXS
        19 to (256 to 50),   // IQ1_S
        20 to (32 to 18),    // IQ4_NL
        21 to (256 to 110),  // IQ3_S
        22 to (256 to 82),   // IQ2_S
        23 to (256 to 136),  // IQ4_XS
        24 to (1 to 1),      // I8
        25 to (1 to 2),      // I16
        26 to (1 to 4),      // I32
        27 to (1 to 8),      // I64
        28 to (1 to 8),      // F64
        29 to (256 to 56),   // IQ1_M
        30 to (1 to 2)       // BF16
    )

    private val typeLabels: Map<Int, String> = mapOf(
        0 to "F32", 1 to "F16", 2 to "Q4_0", 3 to "Q4_1", 6 to "Q5_0", 7 to "Q5_1",
        8 to "Q8_0", 9 to "Q8_1", 10 to "Q2_K", 11 to "Q3_K", 12 to "Q4_K", 13 to "Q5_K",
        14 to "Q6_K", 15 to "Q8_K", 16 to "IQ2_XXS", 17 to "IQ2_XS", 18 to "IQ3_XXS",
        19 to "IQ1_S", 20 to "IQ4_NL", 21 to "IQ3_S", 22 to "IQ2_S", 23 to "IQ4_XS",
        24 to "I8", 25 to "I16", 26 to "I32", 27 to "I64", 28 to "F64", 29 to "IQ1_M",
        30 to "BF16"
    )

    private val fileTypeLabels: Map<Int, String> = mapOf(
        0 to "F32", 1 to "F16", 2 to "Q4_0", 3 to "Q4_1", 4 to "Q4_1/部分 F16", 5 to "Q8_0",
        6 to "Q5_0", 7 to "Q5_1", 8 to "Q2_K", 9 to "Q3_K_S", 10 to "Q3_K_M", 11 to "Q3_K_L",
        12 to "Q4_K_S", 13 to "Q4_K_M", 14 to "Q5_K_S", 15 to "Q5_K_M", 16 to "Q6_K",
        17 to "IQ2_XXS", 18 to "IQ2_XS", 19 to "Q2_K_S", 20 to "IQ3_XS", 21 to "IQ3_XXS",
        22 to "IQ1_S", 23 to "IQ4_NL", 24 to "IQ3_S", 25 to "IQ2_S", 26 to "IQ4_XS",
        27 to "IQ1_M", 28 to "BF16", 29 to "Q4_0_4_4", 30 to "Q4_0_4_8", 31 to "Q4_0_8_8",
        32 to "TQ1_0", 33 to "TQ2_0"
    )

    fun parse(input: InputStream, fileSize: Long, displayName: String): GgufModelInfo {
        val reader = LeReader(input)

        val magic = reader.u32()
        if (magic != MAGIC_GGUF) {
            throw IOException("不是 GGUF 文件：文件头 magic 不匹配")
        }
        val version = reader.u32()
        if (version < 2L || version > 3L) {
            throw IOException("不支持的 GGUF 版本：$version（仅支持 v2 / v3）")
        }
        val tensorCount = reader.u64()
        val kvCount = reader.u64()
        if (tensorCount < 0 || tensorCount > MAX_ENTRIES || kvCount < 0 || kvCount > MAX_ENTRIES) {
            throw IOException("文件头计数异常，可能已损坏")
        }

        val meta = HashMap<String, Any>()
        var kvIndex = 0L
        while (kvIndex < kvCount) {
            val key = reader.string()
            when (val type = reader.u32().toInt()) {
                TYPE_ARRAY -> reader.skipArray() // 词表等大数组整体跳过，避免 OOM
                TYPE_STRING -> meta[key] = reader.string()
                else -> meta[key] = reader.scalar(type)
            }
            kvIndex++
        }

        var parameterCount = 0L
        var tensorBytes = 0L
        var hasTensorStats = true
        val bytesByType = HashMap<Int, Long>()
        var tensorIndex = 0L
        while (tensorIndex < tensorCount) {
            reader.string() // 张量名，本版不需要
            val nDims = reader.u32().toInt()
            if (nDims < 0 || nDims > 8) throw IOException("张量维度异常：$nDims")
            var elements = 1L
            repeat(nDims) { elements *= reader.u64() }
            val type = reader.u32().toInt()
            reader.u64() // 数据区偏移，本版不需要

            parameterCount += elements
            val layout = blockLayout[type]
            if (layout == null) {
                hasTensorStats = false
                tensorBytes += elements * 2
            } else {
                val (blockElements, blockBytes) = layout
                val bytes = (elements / blockElements) * blockBytes +
                    (elements % blockElements) * blockBytes / blockElements
                tensorBytes += bytes
                bytesByType[type] = (bytesByType[type] ?: 0L) + bytes
            }
            tensorIndex++
        }

        val architecture = (meta["general.architecture"] as? String) ?: "unknown"
        val modelName = meta["general.name"] as? String
        val blockCount = meta.int("$architecture.block_count")
        val embeddingLength = meta.int("$architecture.embedding_length")
        val headCount = meta.int("$architecture.attention.head_count")
        val headCountKv = meta.int("$architecture.attention.head_count_kv")
            .takeIf { it > 0 } ?: headCount
        val rawContext = meta.int("$architecture.context_length")

        val fileType = meta.int("general.file_type")
        val dominantType = bytesByType.maxByOrNull { it.value }?.key
        val quantLabel = fileTypeLabels[fileType]
            ?: typeLabels[dominantType ?: -1]
            ?: "未知量化"

        val weightBytes = when {
            tensorBytes > 0L -> tensorBytes
            fileSize > 0L -> fileSize
            else -> 0L
        }

        return GgufModelInfo(
            fileName = displayName,
            fileSizeBytes = fileSize,
            architecture = architecture,
            modelName = modelName?.takeIf { it.isNotBlank() },
            quantLabel = quantLabel,
            parameterCount = parameterCount,
            weightBytes = weightBytes,
            blockCount = blockCount,
            embeddingLength = embeddingLength,
            headCount = headCount,
            headCountKv = headCountKv,
            trainedContext = if (rawContext > 0) rawContext else DEFAULT_CONTEXT,
            contextFromFile = rawContext > 0,
            hasTensorStats = hasTensorStats
        )
    }

    private const val DEFAULT_CONTEXT = 2048

    private fun Map<String, Any>.int(key: String): Int = when (val value = this[key]) {
        is Long -> value.toInt()
        is Double -> value.toInt()
        else -> 0
    }

    private class LeReader(private val input: InputStream) {

        private val buffer = ByteArray(8)

        fun u8(): Int {
            fill(1)
            return buffer[0].toInt() and 0xFF
        }

        fun u16(): Int {
            fill(2)
            return (buffer[0].toInt() and 0xFF) or ((buffer[1].toInt() and 0xFF) shl 8)
        }

        fun u32(): Long {
            fill(4)
            return (buffer[0].toLong() and 0xFF) or
                ((buffer[1].toLong() and 0xFF) shl 8) or
                ((buffer[2].toLong() and 0xFF) shl 16) or
                ((buffer[3].toLong() and 0xFF) shl 24)
        }

        fun u64(): Long {
            fill(8)
            var value = 0L
            for (index in 7 downTo 0) {
                value = (value shl 8) or (buffer[index].toLong() and 0xFF)
            }
            return value
        }

        fun f32(): Double = Float.fromBits(u32().toInt()).toDouble()

        fun f64(): Double = Double.fromBits(u64())

        fun string(): String {
            val length = u64()
            if (length < 0 || length > MAX_STRING_BYTES) {
                throw IOException("字符串长度异常：$length")
            }
            val bytes = ByteArray(length.toInt())
            fill(bytes, bytes.size)
            return String(bytes, StandardCharsets.UTF_8)
        }

        fun scalar(type: Int): Any = when (type) {
            TYPE_UINT8 -> u8().toLong()
            TYPE_INT8 -> u8().toByte().toLong()
            TYPE_UINT16 -> u16().toLong()
            TYPE_INT16 -> u16().toShort().toLong()
            TYPE_UINT32 -> u32()
            TYPE_INT32 -> u32().toInt().toLong()
            TYPE_FLOAT32 -> f32()
            TYPE_BOOL -> u8() != 0
            TYPE_UINT64, TYPE_INT64 -> u64()
            TYPE_FLOAT64 -> f64()
            else -> throw IOException("未知的元数据类型：$type")
        }

        fun skipArray() {
            val elementType = u32().toInt()
            val count = u64()
            if (count < 0 || count > MAX_ENTRIES) {
                throw IOException("数组长度异常：$count")
            }
            if (elementType == TYPE_ARRAY) {
                var index = 0L
                while (index < count) {
                    skipArray()
                    index++
                }
                return
            }
            val fixed = fixedSize(elementType)
            if (fixed > 0) {
                skipExactly(count * fixed)
                return
            }
            if (elementType != TYPE_STRING) {
                throw IOException("未知的数组元素类型：$elementType")
            }
            var index = 0L
            while (index < count) {
                val length = u64()
                if (length < 0 || length > MAX_STRING_BYTES) {
                    throw IOException("字符串长度异常：$length")
                }
                skipExactly(length)
                index++
            }
        }

        private fun fixedSize(type: Int): Long = when (type) {
            TYPE_UINT8, TYPE_INT8, TYPE_BOOL -> 1L
            TYPE_UINT16, TYPE_INT16 -> 2L
            TYPE_UINT32, TYPE_INT32, TYPE_FLOAT32 -> 4L
            TYPE_UINT64, TYPE_INT64, TYPE_FLOAT64 -> 8L
            else -> -1L
        }

        private fun fill(size: Int) = fill(buffer, size)

        private fun fill(target: ByteArray, size: Int) {
            var read = 0
            while (read < size) {
                val count = input.read(target, read, size - read)
                if (count < 0) throw EOFException("文件提前结束")
                read += count
            }
        }

        private fun skipExactly(count: Long) {
            var remaining = count
            while (remaining > 0) {
                val skipped = input.skip(remaining)
                if (skipped > 0) {
                    remaining -= skipped
                } else {
                    val chunk = minOf(remaining, buffer.size.toLong()).toInt()
                    fill(buffer, chunk)
                    remaining -= chunk
                }
            }
        }
    }
}
