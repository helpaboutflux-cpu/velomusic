package dev.lelonio.square.velo.net

import dev.lelonio.square.velo.data.Track
import dev.lelonio.square.velo.data.TrackKind

/**
 * More shorts for a player that never reaches a bottom.
 *
 * A short is looked up the same way the shorts shelf is: YouTube's web answer lists clips
 * in its own shorts shelf, and the hashtag widens an answer that came back thin. The
 * queries follow what is being watched - the words of the current clip, its channel - and
 * fall back to a handful of plain shorts queries, so the twentieth swipe is as full as the
 * first.
 *
 * Nothing is invented: an answer that fails is simply fewer clips, and the caller keeps
 * whatever it already had.
 */
object ShortsFeed {

    /** Generic searches, used in turn so the feed does not become the same ten clips. */
    private val FALLBACK_QUERIES = listOf(
        "shorts",
        "#shorts",
        "쇼츠",
        "shorts music",
        "kpop shorts",
        "dance shorts",
        "shorts funny",
        "shorts live"
    )

    /**
     * The next clips for a feed that already holds [seen].
     *
     * [seedTitle] and [seedArtist] come from the short that is playing: its own words are
     * the sharpest signal of what the listener wants next. [around] is a counter the player
     * raises with every refill so the fallback queries move on.
     */
    suspend fun more(
        seen: Set<String>,
        seedTitle: String? = null,
        seedArtist: String? = null,
        around: Int = 0,
        limit: Int = 12
    ): List<Track> {
        val queries = LinkedHashSet<String>()
        // The words of the clip on screen, when they are words.
        seedTitle?.trim()
            ?.takeIf { it.length in 3..60 && !it.contains("#") }
            ?.split(' ', '/', '|', '-')
            ?.filter { it.length >= 2 }
            ?.take(3)
            ?.joinToString(" ")
            ?.takeIf { it.isNotBlank() }
            ?.let { queries.add("$it 쇼츠") }
        seedArtist?.trim()
            ?.takeIf { it.length >= 2 && it.length <= 24 && !it.equals("youtube", true) }
            ?.let { queries.add("$it 쇼츠") }
        val start = (around * 2).mod(FALLBACK_QUERIES.size)
        repeat(3) { step ->
            queries.add(FALLBACK_QUERIES[(start + step).mod(FALLBACK_QUERIES.size)])
            queries.add(FALLBACK_QUERIES[(start + step + 3).mod(FALLBACK_QUERIES.size)] + " #shorts")
        }

        val out = ArrayList<Track>()
        val local = HashSet<String>(seen)
        for (query in queries.toList()) {
            if (out.size >= limit) break
            val clips = runCatching { InnerTube.searchShorts(query) }.getOrDefault(emptyList())
            clips.forEach { clip ->
                if (out.size >= limit) return@forEach
                if (clip.id.length != 11) return@forEach
                if (!local.add(clip.id)) return@forEach
                out.add(clip.copy(kind = TrackKind.SHORT))
            }
            if (out.size < limit / 2) {
                // The web shelf can be empty for a narrow query; the extractor's shorts
                // filter answers with vertical clips as well, so it fills the rest.
                val extra = runCatching {
                    YouTubeSource.search(query, YouTubeSource.Filter.SHORTS).videos
                }.getOrDefault(emptyList())
                extra.forEach { clip ->
                    if (out.size >= limit) return@forEach
                    if (clip.id.length != 11) return@forEach
                    if (!local.add(clip.id)) return@forEach
                    out.add(clip.copy(kind = TrackKind.SHORT))
                }
            }
        }
        return out
    }
}
