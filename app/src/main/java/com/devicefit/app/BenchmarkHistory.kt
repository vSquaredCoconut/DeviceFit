package com.devicefit.app

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * 一条本机跑分记录。短跑分与长序列测试共用同一结构，
 * 长序列记录额外带上 longTgTokPerSec 与 ctxSize。
 */
data class BenchmarkRecord(
    val timestamp: Long,
    val device: String,
    val modelLabel: String,
    val quant: String,
    val threads: Int,
    val tgTokPerSec: Double,
    val ppTokPerSec: Double,
    val ttftMs: Double,
    val longTgTokPerSec: Double? = null,
    val ctxSize: Int? = null
) {
    /** 展示用的速度：有长序列结果时优先用长序列生成速度。 */
    val displayTg: Double
        get() = longTgTokPerSec ?: tgTokPerSec
}

/**
 * 用 SharedPreferences + JSON 在本机保存最近若干条跑分记录，用于回填建议。
 * 不写数据库、不联网，卸载应用即清除。
 */
object BenchmarkHistory {

    private const val PREFS = "devicefit_history"
    private const val KEY = "records"
    private const val MAX_RECORDS = 20
    private const val MAX_SHOWN = 5

    fun load(context: Context): List<BenchmarkRecord> {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY, null) ?: return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            val records = ArrayList<BenchmarkRecord>(array.length())
            for (i in 0 until array.length()) {
                val obj = array.optJSONObject(i) ?: continue
                records.add(
                    BenchmarkRecord(
                        timestamp = obj.optLong("ts"),
                        device = obj.optString("device"),
                        modelLabel = obj.optString("model"),
                        quant = obj.optString("quant"),
                        threads = obj.optInt("threads"),
                        tgTokPerSec = obj.optDouble("tg", 0.0),
                        ppTokPerSec = obj.optDouble("pp", 0.0),
                        ttftMs = obj.optDouble("ttft", 0.0),
                        longTgTokPerSec = if (obj.has("longTg")) obj.optDouble("longTg") else null,
                        ctxSize = if (obj.has("ctx")) obj.optInt("ctx") else null
                    )
                )
            }
            records.sortedBy { it.timestamp }
        }.getOrDefault(emptyList())
    }

    /** 追加一条记录并持久化，返回保存后的完整列表（最多 [MAX_RECORDS] 条）。 */
    fun append(context: Context, record: BenchmarkRecord): List<BenchmarkRecord> {
        val records = (load(context) + record).takeLast(MAX_RECORDS)
        val array = JSONArray()
        records.forEach { item ->
            val obj = JSONObject()
                .put("ts", item.timestamp)
                .put("device", item.device)
                .put("model", item.modelLabel)
                .put("quant", item.quant)
                .put("threads", item.threads)
                .put("tg", item.tgTokPerSec)
                .put("pp", item.ppTokPerSec)
                .put("ttft", item.ttftMs)
            item.longTgTokPerSec?.let { obj.put("longTg", it) }
            item.ctxSize?.let { obj.put("ctx", it) }
            array.put(obj)
        }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY, array.toString())
            .apply()
        return records
    }

    /** 最近 [MAX_SHOWN] 条，最新的在前，供 UI 直接展示。 */
    fun recent(records: List<BenchmarkRecord>): List<BenchmarkRecord> =
        records.takeLast(MAX_SHOWN).reversed()
}
