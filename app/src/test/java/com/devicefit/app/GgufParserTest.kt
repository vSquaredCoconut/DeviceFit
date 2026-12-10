package com.devicefit.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.nio.charset.StandardCharsets

class GgufParserTest {

    @Test
    fun parsesMetadataAndTensorDirectory() {
        val bytes = buildGguf()
        val info = GgufParser.parse(ByteArrayInputStream(bytes), bytes.size.toLong(), "tiny.gguf")

        assertEquals("llama", info.architecture)
        assertEquals("test-tiny", info.modelName)
        assertEquals("Q4_K_M", info.quantLabel)
        assertEquals(2_048_000L, info.parameterCount)
        assertEquals(1_152_000L, info.weightBytes)
        assertEquals(16, info.blockCount)
        assertEquals(2048, info.embeddingLength)
        assertEquals(16, info.headCount)
        assertEquals(4, info.headCountKv)
        assertEquals(128, info.headDim)
        assertEquals(4096, info.trainedContext)
        assertTrue(info.contextFromFile)
        assertTrue(info.hasTensorStats)
        assertEquals(32_768L, info.kvBytesPerToken())
        assertEquals(33_554_432L, RecommendationEngine.kvBytesPer1kTokens(info))
    }

    @Test
    fun rejectsNonGgufFile() {
        val bytes = "not a gguf file".toByteArray(StandardCharsets.UTF_8)
        try {
            GgufParser.parse(ByteArrayInputStream(bytes), bytes.size.toLong(), "fake.gguf")
            throw AssertionError("应当抛出 IOException")
        } catch (expected: IOException) {
            assertFalse(expected.message.isNullOrBlank())
        }
    }

    private fun buildGguf(): ByteArray {
        val out = ByteArrayOutputStream()
        out.write("GGUF".toByteArray(StandardCharsets.US_ASCII))
        out.u32(3)
        out.u64(1) // tensor count
        out.u64(9) // kv count

        out.kvString("general.architecture", "llama")
        out.kvString("general.name", "test-tiny")
        out.kvU32("general.file_type", 13)
        out.kvU32("llama.block_count", 16)
        out.kvU32("llama.context_length", 4096)
        out.kvU32("llama.embedding_length", 2048)
        out.kvU32("llama.attention.head_count", 16)
        out.kvU32("llama.attention.head_count_kv", 4)

        // 词表数组：验证解析器只跳过内容、不把字符串读进内存
        out.str("tokenizer.ggml.tokens")
        out.u32(9) // ARRAY
        out.u32(8) // STRING
        out.u64(3)
        out.str("hello")
        out.str("world")
        out.str("!")

        // 张量目录：token_embd.weight [2048, 1000]，Q4_K
        out.str("token_embd.weight")
        out.u32(2)
        out.u64(2048)
        out.u64(1000)
        out.u32(12) // Q4_K
        out.u64(0)

        return out.toByteArray()
    }

    private fun ByteArrayOutputStream.u32(value: Long) {
        for (index in 0 until 4) {
            write(((value shr (8 * index)) and 0xFF).toInt())
        }
    }

    private fun ByteArrayOutputStream.u64(value: Long) {
        for (index in 0 until 8) {
            write(((value shr (8 * index)) and 0xFF).toInt())
        }
    }

    private fun ByteArrayOutputStream.str(value: String) {
        val data = value.toByteArray(StandardCharsets.UTF_8)
        u64(data.size.toLong())
        write(data)
    }

    private fun ByteArrayOutputStream.kvString(key: String, value: String) {
        str(key)
        u32(8)
        str(value)
    }

    private fun ByteArrayOutputStream.kvU32(key: String, value: Long) {
        str(key)
        u32(4)
        u32(value)
    }
}
