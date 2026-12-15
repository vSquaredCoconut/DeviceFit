package com.devicefit.app

import android.content.Context
import org.json.JSONObject
import java.io.File

/**
 * 模型缓存目录的唯一入口，负责三件事：
 * 1. 记录「当前活动模型」，让应用重启后不必重新复制几百 MB；
 * 2. 启动时清理残留的 `.part` 与无主模型文件（孤儿）；
 * 3. 统计缓存占用，并提供删除能力。
 *
 * 目录内只保留一个活动模型，与「只存一份、避免占满存储」的策略一致。
 */
object ModelStore {

    private const val PREFS = "devicefit_model"
    private const val KEY_ACTIVE = "active"
    private const val PART_SUFFIX = ".part"

    data class Stored(
        val path: String,
        val fileName: String,
        val fileSizeBytes: Long
    )

    fun dir(context: Context): File = File(context.filesDir, "models")

    fun save(context: Context, stored: Stored) {
        val json = JSONObject()
            .put("path", stored.path)
            .put("name", stored.fileName)
            .put("size", stored.fileSizeBytes)
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_ACTIVE, json.toString())
            .apply()
    }

    fun load(context: Context): Stored? {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_ACTIVE, null) ?: return null
        return runCatching {
            val json = JSONObject(raw)
            Stored(
                path = json.optString("path"),
                fileName = json.optString("name"),
                fileSizeBytes = json.optLong("size")
            )
        }.getOrNull()?.takeIf { it.path.isNotBlank() }
    }

    fun clear(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .remove(KEY_ACTIVE)
            .apply()
    }

    /**
     * 删除残留的 `.part` 与非活动模型文件，返回释放的字节数。
     * [activePath] 为 null 表示没有活动模型，此时目录内所有文件都算孤儿。
     */
    fun cleanup(context: Context, activePath: String?): Long {
        val files = dir(context).listFiles() ?: return 0L
        var freed = 0L
        files.forEach { file ->
            if (!file.isFile) return@forEach
            val orphan = file.name.endsWith(PART_SUFFIX) ||
                activePath == null ||
                file.absolutePath != activePath
            if (orphan) {
                val length = file.length()
                if (file.delete()) freed += length
            }
        }
        return freed
    }

    fun usageBytes(context: Context): Long =
        dir(context).listFiles()?.sumOf { if (it.isFile) it.length() else 0L } ?: 0L

    /** 只删除缓存目录内的文件，路径来自持久化记录，仍做一次父目录校验。 */
    fun delete(context: Context, path: String?): Boolean {
        if (path.isNullOrBlank()) return false
        val file = File(path)
        if (file.parentFile?.absolutePath != dir(context).absolutePath) return false
        return file.delete()
    }
}
