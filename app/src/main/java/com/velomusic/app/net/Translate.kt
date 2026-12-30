package com.velomusic.app.net

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap

/**
 * Free lyric translation, with no key and no account.
 *
 * The Google web bridge (`translate_a/single`) is tried first, then the dictionary bridge
 * (`clients5.google.com/translate_a/t`), which accepts many `q=` parameters in one request
 * and is therefore what a whole lyric page is sent through. When neither answers (a blocked
 * address, a quota), MyMemory translates line by line.
 *
 * Everything translated is kept in memory and in a small on-device file, so a song that was
 * translated once opens translated instantly and offline.
 */
object Translate {

    private const val MAX_CACHE = 4000
    private const val BATCH_CHARS = 1300
    private const val BATCH_LINES = 12

    /** A context page: whole verses at once, with the lines around each other in view. */
    private const val BATCH_PAGE_LINES = 18
    private const val BATCH_PAGE_CHARS = 1200

    private val memory = ConcurrentHashMap<String, String>()
    private var file: File? = null
    private var loaded = false
    private val lock = Any()

    fun init(context: Context) {
        if (file != null) return
        file = File(context.applicationContext.filesDir, "translations.json")
    }

    /** Hangul already: translating Korean into Korean only repeats the line. */
    fun isMostlyKorean(text: String): Boolean {
        val letters = text.count { !it.isWhitespace() }
        if (letters == 0) return true
        val hangul = text.count { it in '가'..'힣' || it in 'ㄱ'..'ㅎ' }
        return hangul.toFloat() / letters >= 0.4f
    }

    /** How many Hangul syllables / jamo a text carries (v2.15.18). */
    fun hangulCount(text: String): Int =
        text.count { it in '\uAC00'..'\uD7A3' || it in '\u3131'..'\u314E' || it in '\u314F'..'\u3163' }

    /**
     * Whether a whole lyric page is left untranslated (v2.15.18).
     *
     * Two cases the per-line [needsTranslation] could not stop at the page level:
     *  - the words are already Hangul: Korean -> Korean only repeats or mangles the line;
     *  - a Korean song whose lyrics carry no Hangul at all: that is a romanised spelling of
     *    the same words ("Saekki songarak geon yaksogeun an..."), and a machine translator
     *    reads the syllables as foreign words and answers nonsense ("약소근 안햇지만 ...").
     */
    fun skipPage(texts: List<String>, koreanTrack: Boolean): Boolean {
        val all = texts.joinToString("\n")
        val letters = all.count { it.isLetter() }
        if (letters == 0) return true
        val hangul = hangulCount(all)
        if (hangul > 0 && hangul.toFloat() / letters >= 0.4f) return true
        if (koreanTrack && hangul == 0) return true
        return false
    }

    /** Lines worth sending: not blank, not pure punctuation, not already Korean. */
    fun needsTranslation(text: String): Boolean {
        val t = text.trim()
        if (t.isEmpty()) return false
        if (t.none { it.isLetter() }) return false
        return !isMostlyKorean(t)
    }

    fun endpoint(text: String): String =
        "https://translate.googleapis.com/translate_a/single?client=gtx&sl=auto&tl=ko&dt=t&q=" +
            encode(text)

    /** Many lines in a single request: the dictionary bridge keeps them in order. */
    fun batchEndpoint(lines: List<String>): String =
        "https://clients5.google.com/translate_a/t?client=dict-chrome-ex&sl=auto&tl=ko" +
            lines.joinToString("") { "&q=" + encode(it) }

    fun myMemoryEndpoint(text: String): String =
        "https://api.mymemory.translated.net/get?q=" + encode(text) + "&langpair=" +
            guessSource(text) + "|ko"

    private fun encode(value: String) = URLEncoder.encode(value, "UTF-8")

    /** Japanese and English are the two non-Korean lyric languages that actually come up. */
    fun guessSource(text: String): String = when {
        text.any { it in 'ぁ'..'ゟ' || it in 'ァ'..'ヿ' } -> "ja"
        else -> "en"
    }

    /**
     * `[[\"번역\",\"en\"],[\"번역2\",\"en\"]]`: the translated line is element 0 of every
     * entry, in the same order the `q=` parameters were sent.
     */
    fun parseBatch(json: String): List<String>? {
        val root = runCatching { JSONArray(json) }.getOrNull() ?: return null
        val out = ArrayList<String>(root.length())
        for (i in 0 until root.length()) {
            val entry = root.optJSONArray(i) ?: return null
            val text = entry.optString(0)
            out.add(text)
        }
        return out.takeIf { it.isNotEmpty() }
    }

    /** `[[[\"번역\",\"원문\",...],[\"번역2\",...]],null,\"en\"]`, sentence chunks joined. */
    fun parseResponse(json: String): String? {
        val root = runCatching { JSONArray(json) }.getOrNull() ?: return null
        val chunks = root.optJSONArray(0) ?: return null
        val sb = StringBuilder()
        for (i in 0 until chunks.length()) {
            val part = chunks.optJSONArray(i) ?: continue
            val text = part.optString(0)
            if (text.isNotEmpty()) sb.append(text)
        }
        return sb.toString().trim().ifEmpty { null }
    }

    /**
     * The same answer split back into the lines that were sent (v2.6.0).
     *
     * When `q` holds newlines the bridge answers with one chunk per line, each keeping its
     * own `\n`; that is what lets a whole verse be translated in one request with the
     * sentence before it as context instead of a line at a time. The list is only usable
     * when its size matches what was sent - a merged or split line is detected by the
     * caller and the line-by-line path takes over.
     */
    fun parseLines(json: String): List<String>? {
        val root = runCatching { JSONArray(json) }.getOrNull() ?: return null
        val chunks = root.optJSONArray(0) ?: return null
        val out = ArrayList<String>()
        for (i in 0 until chunks.length()) {
            val part = chunks.optJSONArray(i) ?: continue
            val text = part.optString(0)
            if (text.isEmpty()) continue
            val pieces = text.split('\n')
            if (pieces.size == 1) {
                val only = clean(text)
                if (only.isNotEmpty()) out.add(only)
            } else {
                for (piece in pieces) {
                    val value = clean(piece)
                    if (value.isEmpty()) {
                        // A blank piece is a blank line that was sent: keep the slot so the
                        // result still lines up with the input.
                        out.add("")
                    } else {
                        out.add(value)
                    }
                }
                // The bridge ends every line with the newline it was given; its split leaves
                // one empty tail that was not a line of the song.
                if (out.isNotEmpty() && out.last().isEmpty()) out.removeAt(out.lastIndex)
            }
        }
        return out.ifEmpty { null }
    }

    /**
     * A translated line as it is shown: no surrounding space, no doubled spaces, no stray
     * leading dash or bullet the translator echoed from the source's layout (v2.6.0).
     */
    fun clean(text: String): String {
        var value = text.replace("\u00A0", " ").trim()
        value = value.replace(Regex("[ \\t]{2,}"), " ")
        value = value.removePrefix("- ").removePrefix("• ")
        return value.trim()
    }

    /**
     * The batches a page is sent in: at most [maxLines] lines or [maxChars] characters, in
     * order, so no request is too long for the bridge and no line is lost.
     */
    fun batchesOf(
        indices: List<Int>,
        textOf: (Int) -> String,
        maxLines: Int = BATCH_PAGE_LINES,
        maxChars: Int = BATCH_PAGE_CHARS
    ): List<List<Int>> {
        val out = ArrayList<MutableList<Int>>()
        var current = ArrayList<Int>()
        var chars = 0
        for (i in indices) {
            val length = key(textOf(i)).length + 3
            if (current.isNotEmpty() && (chars + length > maxChars || current.size >= maxLines)) {
                out.add(current)
                current = ArrayList()
                chars = 0
            }
            current.add(i)
            chars += length
        }
        if (current.isNotEmpty()) out.add(current)
        return out
    }

    fun parseMyMemory(json: String): String? {
        val root = runCatching { JSONObject(json) }.getOrNull() ?: return null
        if (root.optInt("responseStatus", 200) != 200) return null
        val text = root.optJSONObject("responseData")?.optString("translatedText").orEmpty()
        return text.trim().ifEmpty { null }
    }

    fun key(text: String): String = text.trim().replace(Regex("\\s+"), " ")

    fun cached(text: String): String? {
        ensureLoaded()
        return memory[key(text)]
    }

    private fun ensureLoaded() {
        if (loaded) return
        synchronized(lock) {
            if (loaded) return
            loaded = true
            val f = file ?: return
            runCatching {
                if (!f.exists()) return@runCatching
                val root = JSONObject(f.readText())
                val keys = root.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    val v = root.optString(k)
                    if (v.isNotBlank()) memory[k] = v
                }
            }
        }
    }

    private fun storeMany(pairs: Map<String, String>) {
        if (pairs.isEmpty()) return
        pairs.forEach { (input, output) -> memory[key(input)] = output }
        if (memory.size > MAX_CACHE) {
            memory.keys.take(memory.size - MAX_CACHE).forEach { memory.remove(it) }
        }
        val f = file ?: return
        runCatching {
            val root = JSONObject()
            memory.forEach { (k, v) -> root.put(k, v) }
            val tmp = File(f.parentFile, f.name + ".tmp")
            tmp.writeText(root.toString())
            if (f.exists()) f.delete()
            tmp.renameTo(f)
        }
    }

    /** One line through the two Google bridges, then MyMemory. Null when all fail. */
    suspend fun line(text: String): String? = withContext(Dispatchers.IO) {
        ensureLoaded()
        val k = key(text)
        if (k.isEmpty()) return@withContext null
        memory[k]?.let { return@withContext it }
        if (!needsTranslation(k)) return@withContext null

        val google = runCatching {
            Http.get(endpoint(k)).use { resp ->
                if (!resp.isSuccessful) null else parseResponse(resp.body?.string().orEmpty())
            }
        }.getOrNull()
        if (google != null) {
            storeMany(mapOf(k to google))
            return@withContext google
        }

        val dictionary = runCatching {
            Http.get(batchEndpoint(listOf(k))).use { resp ->
                if (!resp.isSuccessful) null else parseBatch(resp.body?.string().orEmpty())?.firstOrNull()
            }
        }.getOrNull()
        if (!dictionary.isNullOrBlank()) {
            storeMany(mapOf(k to dictionary))
            return@withContext dictionary
        }

        val memory2 = runCatching {
            Http.get(myMemoryEndpoint(k)).use { resp ->
                if (!resp.isSuccessful) null else parseMyMemory(resp.body?.string().orEmpty())
            }
        }.getOrNull()
        if (!memory2.isNullOrBlank() && !memory2.equals(k, ignoreCase = true)) {
            storeMany(mapOf(k to memory2))
            return@withContext memory2
        }
        null
    }

    /**
     * Translates a whole lyric page. Lines already Korean, blank or translated before are
     * skipped; the rest are sent in a few ordered batches, so a long song is a handful of
     * requests rather than one per line.
     */
    suspend fun lines(input: List<String>): Map<Int, String> = withContext(Dispatchers.IO) {
        ensureLoaded()
        val out = HashMap<Int, String>()
        val todo = ArrayList<Int>()
        input.indices.forEach { i ->
            val text = key(input[i])
            if (!needsTranslation(text)) return@forEach
            val hit = memory[text]
            if (hit != null) out[i] = hit else todo.add(i)
        }
        if (todo.isEmpty()) return@withContext out

        val pendingStore = java.util.concurrent.ConcurrentHashMap<String, String>()

        // First the page: whole verses in one request, each line with the lines around it
        // for context (v2.6.0). A verse that comes back with the wrong number of lines is
        // left for the line-by-line path below rather than shifted onto another line.
        val pages = batchesOf(todo, textOf = { input[it] })
        for (page in pages) {
            val texts = page.map { key(input[it]) }
            val translated = runCatching {
                Http.get(endpoint(texts.joinToString("\n"))).use { resp ->
                    if (!resp.isSuccessful) null else parseLines(resp.body?.string().orEmpty())
                }
            }.getOrNull()
            if (translated == null || translated.size != page.size) continue
            page.forEachIndexed { position, index ->
                val value = translated[position]
                if (value.isNotBlank() && !value.equals(texts[position], true)) {
                    out[index] = value
                    pendingStore[texts[position]] = value
                }
            }
        }
        val left = todo.filter { it !in out }
        if (left.isEmpty()) {
            storeMany(pendingStore)
            return@withContext out
        }

        // Batch by request size so no url grows past what the bridge accepts.
        val batches = ArrayList<MutableList<Int>>()
        var current = ArrayList<Int>()
        var chars = 0
        for (i in left) {
            val length = key(input[i]).length + 3
            if (current.isNotEmpty() && (chars + length > BATCH_CHARS || current.size >= BATCH_LINES)) {
                batches.add(current)
                current = ArrayList()
                chars = 0
            }
            current.add(i)
            chars += length
        }
        if (current.isNotEmpty()) batches.add(current)

        coroutineScope {
            batches.map { batch ->
                async {
                    val texts = batch.map { key(input[it]) }
                    val translated = runCatching {
                        Http.get(batchEndpoint(texts)).use { resp ->
                            if (!resp.isSuccessful) null else parseBatch(resp.body?.string().orEmpty())
                        }
                    }.getOrNull()
                    if (translated != null && translated.size == batch.size) {
                        synchronized(out) {
                            batch.forEachIndexed { position, index ->
                                val value = clean(translated[position])
                                if (value.isNotBlank() && !value.equals(texts[position], true)) {
                                    out[index] = value
                                    pendingStore[texts[position]] = value
                                }
                            }
                        }
                    } else {
                        // The batch bridge failed: fall back line by line.
                        batch.forEach { index ->
                            val value = runCatching { line(input[index]) }.getOrNull()
                            if (value != null) synchronized(out) { out[index] = value }
                        }
                    }
                }
            }.awaitAll()
        }
        storeMany(pendingStore)
        out
    }
}
