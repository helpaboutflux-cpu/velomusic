package com.velomusic.app.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * The chart and genre answers of the last half hour (v2.9.2).
 *
 * The listener's read of a slow first screen was that the app "다 불러오느라" waits, and a
 * chart that is re-fetched on every launch - twice, once for 지금 인기 and once for 빠르게
 * 선택 - is most of that wait. These answers do not change from one minute to the next: the
 * TOP 100 is a daily ranking and a genre mix is a shelf of popular songs. So they are kept on
 * the device for thirty minutes, and a relaunch inside that window draws at once and asks for
 * nothing. The rows go through the same [Track] json as the home cache, so a row read back is
 * the row that was saved.
 */
object ChartCache {

    /** How long an answer is reused. */
    const val TTL_MS = 30L * 60 * 1000

    private const val FILE = "chart_cache.json"

    /** How many keys are kept: two charts, five genres, and room for a change of source. */
    private const val MAX_KEYS = 12

    private fun file(context: Context): File = File(context.applicationContext.filesDir, FILE)

    private fun read(context: Context): JSONObject = runCatching {
        val f = file(context)
        if (!f.exists()) JSONObject() else JSONObject(f.readText())
    }.getOrDefault(JSONObject())

    /** The rows saved under [key] inside [TTL_MS], or null when there are none that fresh. */
    fun get(context: Context, key: String, now: Long = System.currentTimeMillis()): List<Track>? {
        val root = read(context)
        val entry = root.optJSONObject(key) ?: return null
        val at = entry.optLong("at", 0L)
        if (at <= 0L || now - at >= TTL_MS) return null
        val rows = entry.optJSONArray("rows") ?: return null
        val out = ArrayList<Track>(rows.length())
        for (i in 0 until rows.length()) {
            rows.optJSONObject(i)?.let { row ->
                runCatching { Track.fromJson(row) }.getOrNull()
                    ?.takeIf { it.id.isNotBlank() }
                    ?.let { out.add(it) }
            }
        }
        return out.ifEmpty { null }
    }

    fun put(context: Context, key: String, rows: List<Track>, now: Long = System.currentTimeMillis()) {
        if (rows.isEmpty()) return
        runCatching {
            val root = read(context)
            val fresh = JSONObject()
            fresh.put("at", now)
            val array = JSONArray()
            rows.forEach { array.put(it.toJson()) }
            fresh.put("rows", array)
            root.put(key, fresh)
            // Old keys go first: the file is a handful of kilobytes, but a source the listener
            // changed away from does not need to sit there for ever.
            if (root.length() > MAX_KEYS) {
                val oldest = root.keys().asSequence()
                    .filter { it != key }
                    .sortedBy { root.optJSONObject(it)?.optLong("at", 0L) ?: 0L }
                    .take(root.length() - MAX_KEYS)
                    .toList()
                oldest.forEach { root.remove(it) }
            }
            val target = file(context)
            val tmp = File(target.parentFile, "$FILE.tmp")
            tmp.writeText(root.toString())
            if (!tmp.renameTo(target)) {
                target.writeText(root.toString())
                tmp.delete()
            }
        }
    }

    fun clear(context: Context) {
        runCatching { file(context).delete() }
    }
}
