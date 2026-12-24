package dev.lelonio.square.velo.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * The home page as it was the last time it loaded.
 *
 * The home is built from four network answers, and on a phone that just woke up - or on a
 * network that is holding the requests - those answers take seconds. Until v2.8.0 the page
 * spent that time as a loading spinner, so entering the app showed an empty screen with the
 * 빠르게 선택 row still turning, and a refresh that came back short (a blocked endpoint, a
 * timeout) could replace a full page with two rows or with the error box.
 *
 * The sections are written to one small file whenever a load succeeds and read before the
 * first frame, so the page is there at once and the network only refreshes it quietly. A
 * section that the new answer does not carry is kept, never dropped (v2.8.0).
 *
 * Plain data in and out, so the round trip and the merge are checked without a device
 * ([dev.lelonio.square.velo.V280Test]).
 */
object HomeCache {

    /**
     * Whose page this is (v2.15.0). Every profile builds its own home from its own taste, so
     * the saved page is per profile; the first profile keeps the file the app has always used.
     */
    @Volatile private var profileId: String = Profiles.DEFAULT_ID

    /** Switches the cached page to another profile's (v2.15.0). */
    fun useProfile(id: String) {
        val target = Profiles.normalize(id)
        if (target == profileId) return
        profileId = target
        memo = null
    }

    private const val FILE = "home_sections.json"

    /** A cached page older than this is only used when the network could not answer at all. */
    const val FRESH_MS = 12L * 60 * 60 * 1000

    /**
     * How many shelves the saved page may hold (v2.14.9).
     *
     * The page used to keep every shelf it had ever seen: a YouTube Music carousel title that
     * came back one week and not the next stayed at the end of the cache for ever, so every
     * launch saved - and parsed, and sorted, and searched - a page that grew by a shelf or two
     * each time. The cap is far above the twelve-odd shelves a real home holds; anything
     * beyond it is an old shelf the answer no longer names.
     */
    const val MAX_SECTIONS = 16

    private fun file(context: Context): File =
        File(context.applicationContext.filesDir, Profiles.homeCacheFileName(profileId))

    /**
     * The page this process has already parsed (v2.14.1).
     *
     * A launch reads the cache once, on a background lane, and then builds the home from it
     * more than once - 빠르게 선택 reads the remembered row twice, with the network off and
     * then on. Parsing the file again each time put the launch's own cache back on the main
     * thread, which is the wait this build is removing; the parsed page is kept instead. A
     * save or a clear replaces it, so nothing stale is ever served.
     */
    @Volatile private var memo: List<MusicSection>? = null

    fun save(context: Context, sections: List<MusicSection>) {
        if (sections.isEmpty()) return
        // The save is bounded so a shelf that stops arriving cannot stay in the file for ever
        // (v2.14.9). The page is in the answer's own order, so the stale rows - which the merge
        // puts last - are the ones this cuts.
        val kept = sections
            .filter { it.tracks.isNotEmpty() || it.cards.isNotEmpty() }
            .take(MAX_SECTIONS)
        if (kept.isEmpty()) return
        memo = kept
        runCatching {
            val rows = JSONArray()
            kept.forEach { rows.put(sectionToJson(it)) }
            val root = JSONObject()
                .put("savedAt", System.currentTimeMillis())
                .put("sections", rows)
            val target = file(context)
            val tmp = File(target.parentFile, target.name + ".tmp")
            tmp.writeText(root.toString())
            if (!tmp.renameTo(target)) {
                target.writeText(root.toString())
                tmp.delete()
            }
        }
    }

    fun load(context: Context): List<MusicSection> = memo ?: runCatching {
        val f = file(context)
        if (!f.exists()) return emptyList()
        val root = JSONObject(f.readText())
        val rows = root.optJSONArray("sections") ?: return emptyList()
        val out = ArrayList<MusicSection>(rows.length())
        for (i in 0 until rows.length()) {
            rows.optJSONObject(i)?.let { o -> sectionFromJson(o)?.let { out.add(it) } }
        }
        out.filter { it.tracks.isNotEmpty() || it.cards.isNotEmpty() }
    }.getOrDefault(emptyList()).also { memo = it }

    fun clear(context: Context) {
        memo = null
        runCatching { file(context).delete() }
    }

    private fun sectionToJson(section: MusicSection): JSONObject = JSONObject().apply {
        put("title", section.title)
        val tracks = JSONArray()
        section.tracks.forEach { tracks.put(it.toJson()) }
        put("tracks", tracks)
        val cards = JSONArray()
        section.cards.forEach { cards.put(cardToJson(it)) }
        put("cards", cards)
    }

    private fun sectionFromJson(o: JSONObject): MusicSection? {
        val title = o.optString("title").takeIf { it.isNotBlank() } ?: return null
        val tracks = ArrayList<Track>()
        o.optJSONArray("tracks")?.let { rows ->
            for (i in 0 until rows.length()) {
                rows.optJSONObject(i)?.let { row ->
                    runCatching { Track.fromJson(row) }.getOrNull()
                        ?.takeIf { it.id.isNotBlank() }
                        ?.let { tracks.add(it) }
                }
            }
        }
        val cards = ArrayList<BrowseCard>()
        o.optJSONArray("cards")?.let { rows ->
            for (i in 0 until rows.length()) {
                rows.optJSONObject(i)?.let { row ->
                    cardFromJson(row)?.let { cards.add(it) }
                }
            }
        }
        return MusicSection(title = title, tracks = tracks, cards = cards)
    }

    private fun cardToJson(card: BrowseCard): JSONObject = JSONObject().apply {
        put("id", card.id)
        put("title", card.title)
        put("subtitle", card.subtitle)
        put("thumbnail", card.thumbnail.orEmpty())
        put("pageType", card.pageType)
    }

    private fun cardFromJson(o: JSONObject): BrowseCard? {
        val id = o.optString("id").takeIf { it.isNotBlank() } ?: return null
        return BrowseCard(
            id = id,
            title = o.optString("title"),
            subtitle = o.optString("subtitle"),
            thumbnail = o.optString("thumbnail").takeIf { it.isNotBlank() },
            pageType = o.optString("pageType")
        )
    }
}

/**
 * How a freshly built home is laid over the cached one.
 *
 * The rule is the one the listener asked for: the network may improve a shelf and may add
 * new ones, but it may never take a shelf away because its own answer came back empty. The
 * cached page therefore keeps every section whose title the new answer does not name, and a
 * named section keeps the cached rows when the new answer for it is empty. The order is the
 * new answer's, with the missing sections following in the order they had.
 *
 * Pure, so the rule is checked on its own ([dev.lelonio.square.velo.V280Test]).
 */
object HomeMerge {

    /** The row that makes the home's first screen; it is never left empty. */
    const val QUICK = "빠르게 선택"

    /**
     * Fills the page that is already on screen, in the order it is already in (v2.9.2).
     *
     * [merge] puts the new answer first, which is right when the two are one launch apart. A
     * page that fills while the listener watches cannot move under their eyes, though: a row
     * keeps its place and is replaced in it, and a title the page does not have yet is added
     * at the end. A placeholder row (titled, no songs) is replaced by its own answer.
     */
    fun fill(
        shown: List<MusicSection>,
        incoming: List<MusicSection>,
        limit: Int = HomeCache.MAX_SECTIONS
    ): List<MusicSection> {
        if (incoming.isEmpty()) return shown
        if (shown.isEmpty()) return if (incoming.size > limit) incoming.take(limit) else incoming
        val byTitle = incoming.associateBy { it.title }
        val out = ArrayList<MusicSection>(shown.size + incoming.size)
        val used = HashSet<String>()
        shown.forEach { row ->
            used.add(row.title)
            val fresh = byTitle[row.title]
            val hasData = fresh != null && (fresh.tracks.isNotEmpty() || fresh.cards.isNotEmpty())
            out.add(if (hasData) fresh!! else row)
        }
        incoming.forEach { row -> if (row.title !in used) out.add(row) }
        if (out.size <= limit) return out
        // v2.14.9: a shelf the new answer no longer names is dropped from the oldest end first
        // once the page is over its cap; shelves that arrived with this answer always stay.
        val freshTitles = byTitle.keys
        var excess = out.size - limit
        for (i in out.indices.reversed()) {
            if (excess <= 0) break
            if (out[i].title !in freshTitles) {
                out.removeAt(i)
                excess--
            }
        }
        return if (out.size > limit) out.take(limit) else out
    }

    fun merge(cached: List<MusicSection>, fresh: List<MusicSection>): List<MusicSection> {
        if (fresh.isEmpty()) return cached
        if (cached.isEmpty()) return fresh
        val byTitle = cached.associateBy { it.title }
        val merged = ArrayList<MusicSection>(fresh.size + cached.size)
        val used = HashSet<String>()
        fresh.forEach { section ->
            used.add(section.title)
            val old = byTitle[section.title]
            merged.add(
                when {
                    section.tracks.isEmpty() && section.cards.isEmpty() && old != null -> old
                    section.tracks.isEmpty() && old != null && old.tracks.isNotEmpty() ->
                        section.copy(tracks = old.tracks)
                    section.cards.isEmpty() && old != null && old.cards.isNotEmpty() ->
                        section.copy(cards = old.cards)
                    else -> section
                }
            )
        }
        cached.forEach { section ->
            if (section.title !in used && (section.tracks.isNotEmpty() || section.cards.isNotEmpty())) {
                merged.add(section)
            }
        }
        // 빠르게 선택 sits first when it is there at all: it is the one row a fresh home
        // starts from, and a merge must not bury it under shelves that were slower.
        val quick = merged.firstOrNull { it.title == QUICK && it.tracks.isNotEmpty() }
        if (quick != null) {
            merged.removeAll { it === quick }
            merged.add(0, quick)
        }
        return merged
    }
}
