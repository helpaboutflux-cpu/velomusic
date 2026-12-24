package dev.lelonio.square.velo.net

import dev.lelonio.square.velo.data.BlockStore
import dev.lelonio.square.velo.data.Track
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout

/**
 * The songs that would sit well at the end of a playlist.
 *
 * A playlist is a mood, not a song: the artists on it, the albums they come from and the
 * words in their titles say what else belongs. The list is built from the catalogue's own
 * answers for the artists that appear most on the playlist, widened by the YouTube Music
 * radio of the last song, and then ranked against the playlist itself - a song by an artist
 * already on it first, then one from the same album, then one whose title shares a word.
 * Nothing already on the playlist is suggested, and nothing the listener blocked.
 *
 * [rank] is pure, so the ordering can be tested without a network.
 */
object PlaylistSuggester {

    /** How many of the playlist's artists are asked; three is enough for a mood. */
    private const val SEED_ARTISTS = 3

    /** The order of a pool of candidates for [seeds]. */
    fun rank(seeds: List<Track>, candidates: List<Track>, limit: Int = 12): List<Track> {
        if (seeds.isEmpty() || candidates.isEmpty() || limit <= 0) return emptyList()
        val seedArtists = seeds.map { ArtistNames.normalize(it.artist) }.filter { it.isNotEmpty() }.toSet()
        val seedAlbums = seeds.mapNotNull { it.album?.let(ArtistNames::normalize) }.filter { it.isNotEmpty() }.toSet()
        val seedWords = seeds.flatMap { words(it.title) }.toSet()
        val alreadyTitles = seeds.map { ArtistNames.songKey(it.title, it.artist) }.toSet()
        val alreadyIds = seeds.map { it.id }.toSet()

        val scored = ArrayList<Pair<Int, Track>>(candidates.size)
        val seen = HashSet<String>()
        for (row in candidates) {
            if (row.id.isBlank() || row.title.isBlank()) continue
            if (row.isLocal) continue
            if (row.id in alreadyIds) continue
            val key = ArtistNames.songKey(row.title, row.artist)
            if (key in alreadyTitles) continue
            if (!seen.add(key)) continue
            var score = 0
            val artist = ArtistNames.normalize(row.artist)
            if (artist.isNotEmpty() && seedArtists.any { it == artist || (it.length >= 3 && artist.contains(it)) }) score += 3
            val album = row.album?.let(ArtistNames::normalize).orEmpty()
            if (album.isNotEmpty() && album in seedAlbums) score += 2
            val overlap = words(row.title).count { it in seedWords }
            score += overlap.coerceAtMost(2)
            scored.add(score to row)
        }
        // A stable sort: equal scores keep the catalogue's own relevance order.
        return scored.sortedByDescending { it.first }
            .map { it.second }
            .take(limit)
    }

    /** Words of a title worth comparing, without the noise of a remix or a featuring. */
    fun words(title: String): List<String> =
        title.lowercase()
            .replace(Regex("\\([^)]*\\)|\\[[^]]*]"), " ")
            .split(Regex("[\\s\\-–—,./|]+"))
            .map { it.trim() }
            .filter { it.length >= 2 && it !in NOISE }

    private val NOISE = setOf(
        "feat", "ft", "remix", "version", "ver", "official", "video", "mv", "the", "and",
        "with", "from", "prod", "live", "audio", "lyrics", "inst"
    )

    /**
     * The suggestion list for a playlist: the artists on it, the radio of its last song, and
     * the chart only if those two answer too little.
     */
    suspend fun suggest(seeds: List<Track>, limit: Int = 12): List<Track> = withContext(Dispatchers.IO) {
        if (seeds.isEmpty()) return@withContext emptyList()
        val artists = seeds.map { it.artist.trim() }
            .filter { it.length >= 2 }
            .distinctBy { ArtistNames.normalize(it) }
            .take(SEED_ARTISTS)
        val seed = seeds.lastOrNull { !it.isLocal && it.id.isNotBlank() }

        val pool = coroutineScope {
            val byArtist = artists.map { artist ->
                async {
                    runCatching { withTimeout(8_000) { ITunes.artistSongs(artist, 10) } }.getOrDefault(emptyList())
                }
            }
            val radio = seed?.let {
                async {
                    runCatching { withTimeout(7_000) { InnerTube.musicRelated(it.id) } }.getOrDefault(emptyList())
                }
            }
            val gathered = ArrayList<Track>()
            byArtist.forEach { gathered += it.await() }
            radio?.await()?.let { gathered += it }
            gathered
        }

        var ranked = rank(seeds, BlockStore.currentOrEmpty().filter(pool), limit)
        if (ranked.size < 3) {
            val chart = runCatching { withTimeout(8_000) { ITunes.topSongs(30) } }.getOrDefault(emptyList())
            ranked = rank(seeds, BlockStore.currentOrEmpty().filter(pool + chart), limit)
        }
        ranked
    }
}
