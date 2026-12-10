package com.velomusic.app.data

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * One line the listener wrote about a record on the Moment shelf (v2.12.0).
 *
 * [key] is the shelf item's own key, so an album keeps its diary whether the app is opened
 * from the home or from the shelf's page. [title] and [artist] are kept beside it only so a
 * "일기 쓴 항목만" row can be read without the shelf being rebuilt.
 */
data class DiaryEntry(
    val key: String,
    val text: String,
    val title: String,
    val artist: String,
    val updatedAt: Long
)

/**
 * The diaries of the Moment shelf: one short note per album or single, written, edited and
 * deleted from the record's own sheet.
 *
 * The whole text is the listener's, so it is written to this app's own storage as it is
 * typed and kept across restarts. It is a small file of its own rather than a field of the
 * library: a diary is never merged with another device's listens, and losing the file must
 * not take the playlists with it.
 *
 * Every write goes through one lane, the way the library's do, so two fast saves cannot
 * race for the temporary file.
 */
class DiaryStore private constructor(context: Context) {

    private val writes = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(1))
    private val file = File(context.filesDir, "moment_diary.json")
    private val lock = Any()

    private val _state = MutableStateFlow(read())
    val state: StateFlow<Map<String, DiaryEntry>> = _state.asStateFlow()

    private fun read(): Map<String, DiaryEntry> {
        if (!file.exists()) return emptyMap()
        return runCatching {
            val root = JSONObject(file.readText())
            val arr = root.optJSONArray("entries") ?: return emptyMap()
            val out = LinkedHashMap<String, DiaryEntry>(arr.length())
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val key = o.optString("key")
                val text = o.optString("text").trim()
                if (key.isBlank() || text.isBlank()) continue
                out[key] = DiaryEntry(
                    key = key,
                    text = text,
                    title = o.optString("title"),
                    artist = o.optString("artist"),
                    updatedAt = o.optLong("at", 0L)
                )
            }
            out
        }.getOrDefault(emptyMap())
    }

    /** The note on one record, or null when nothing was written. */
    fun entry(key: String): DiaryEntry? = _state.value[key]

    fun has(key: String): Boolean = _state.value[key]?.text?.isNotBlank() == true

    /** The keys that carry a note, for the shelf's "일기 쓴 항목만" filter. */
    fun keys(): Set<String> = _state.value.keys

    /** How many records have a diary. */
    val count: Int get() = _state.value.size

    /**
     * Writes the note on a record. A blank text deletes it, which is how the sheet's 지우기
     * behaves when the listener empties the line again. Returns the stored entry, or null
     * when the note was removed or refused.
     */
    fun save(key: String, text: String, title: String = "", artist: String = ""): DiaryEntry? {
        if (key.isBlank()) return null
        val clean = text.trim().take(MAX_LEN)
        if (clean.isEmpty()) {
            delete(key)
            return null
        }
        val entry = DiaryEntry(
            key = key,
            text = clean,
            title = title.trim(),
            artist = artist.trim(),
            updatedAt = System.currentTimeMillis()
        )
        mutate { it + (key to entry) }
        return entry
    }

    fun delete(key: String) {
        if (key.isBlank() || key !in _state.value) return
        mutate { it - key }
    }

    private fun mutate(block: (Map<String, DiaryEntry>) -> Map<String, DiaryEntry>) {
        val next = synchronized(lock) {
            block(_state.value).also { _state.value = it }
        }
        writes.launch { persist(next) }
    }

    private fun persist(snapshot: Map<String, DiaryEntry>) {
        if (snapshot !== _state.value) return
        runCatching {
            val root = JSONObject().apply {
                put(
                    "entries",
                    JSONArray().apply {
                        snapshot.values.forEach { entry ->
                            put(
                                JSONObject().apply {
                                    put("key", entry.key)
                                    put("text", entry.text)
                                    put("title", entry.title)
                                    put("artist", entry.artist)
                                    put("at", entry.updatedAt)
                                }
                            )
                        }
                    }
                )
            }
            val tmp = File(file.parentFile, file.name + ".tmp")
            tmp.writeText(root.toString())
            if (!tmp.renameTo(file)) {
                file.writeText(root.toString())
                tmp.delete()
            }
        }
    }

    companion object {
        /** A note is one line about a record, not a page. */
        const val MAX_LEN = 200

        @Volatile private var instance: DiaryStore? = null

        fun get(context: Context): DiaryStore =
            instance ?: synchronized(this) {
                instance ?: DiaryStore(context.applicationContext).also { instance = it }
            }

        /** Drops the cached store; used by the tests so each one starts from its own file. */
        internal fun reset() {
            synchronized(this) { instance = null }
        }
    }
}
