package dev.lelonio.square.velo.data

import java.util.Calendar
import java.util.TimeZone
import kotlin.random.Random

/**
 * "오늘의 나만의 믹스": one playlist a day, built from what this listener actually does.
 *
 * The recipe is the same every day and the material is the listener's own: the songs the
 * profile says are loved, what was heard in the last days, other songs by the artists that
 * are played most, and a few new releases to keep the mix from becoming a loop. The day is
 * the seed - the order is the same all day and a different order tomorrow - so opening the
 * home twice never reshuffles the mix under the finger.
 *
 * The mix is a real playlist with an id of its date (`mix_2026-12-06`). It is written once
 * per day and kept, so it is still there tomorrow under the same name, and the same day is
 * never built twice.
 *
 * Pure, so the recipe can be tested without a network.
 */
data class DailyMixPlan(
    val id: String,
    val name: String,
    /** The line under the name: what the mix was made from. */
    val recipe: String,
    val tracks: List<Track>
)

object DailyMix {

    const val ID_PREFIX = "mix_"

    /** How many generated mixes stay in the library; older ones are pruned. */
    const val KEEP_DAYS = 14

    /** "2026-12-06", in the device's own time zone. */
    fun key(now: Long = System.currentTimeMillis(), zone: TimeZone = TimeZone.getDefault()): String {
        val cal = Calendar.getInstance(zone).apply { timeInMillis = now }
        val y = cal.get(Calendar.YEAR)
        val m = cal.get(Calendar.MONTH) + 1
        val d = cal.get(Calendar.DAY_OF_MONTH)
        return "%04d-%02d-%02d".format(y, m, d)
    }

    fun isMix(id: String?): Boolean = id.orEmpty().startsWith(ID_PREFIX)

    fun playlistId(key: String): String = ID_PREFIX + key

    fun keyOfId(id: String): String = id.removePrefix(ID_PREFIX)

    /** "12월 6일의 선곡" - the playlist's own name. */
    fun name(key: String): String {
        val (month, day) = dayOf(key)
        return "${month}월 ${day}일의 선곡"
    }

    /**
     * The name the day's mix gets when the listener keeps it: "오늘의 믹스 (12월 6일)".
     * Unlike [name] it says what it is, because it sits in the library among the playlists
     * the listener made themselves.
     */
    fun savedName(key: String): String {
        val (month, day) = dayOf(key)
        return "오늘의 믹스 (${month}월 ${day}일)"
    }

    /** "2026-12-06" -> ("12", "6"). */
    private fun dayOf(key: String): Pair<String, String> {
        val parts = key.split('-')
        val month = parts.getOrNull(1)?.trimStart('0')?.ifBlank { "0" } ?: "0"
        val day = parts.getOrNull(2)?.trimStart('0')?.ifBlank { "0" } ?: "0"
        return month to day
    }

    fun recipe(tracks: Int, artists: Int): String =
        if (artists > 0) "내 취향 · 최근 들은 곡 · 새로운 곡 ${tracks}곡" else "내 취향으로 고른 ${tracks}곡"

    /**
     * The tracks of the day's mix, in the day's own order.
     *
     * [favorites] and [recent] come from the device, [artistSongs] and [newSongs] from the
     * catalogue for the artists the profile ranks highest. Anything the listener blocked is
     * removed here too, so a blocked song can never re-enter through the mix.
     */
    fun compose(
        key: String,
        profile: TasteProfile?,
        recent: List<Track>,
        favorites: List<Track>,
        artistSongs: List<Track> = emptyList(),
        newSongs: List<Track> = emptyList(),
        blocked: Blocklist = Blocklist(),
        limit: Int = 25
    ): List<Track> {
        val out = ArrayList<Track>()
        val seen = HashSet<String>()

        fun add(list: List<Track>, max: Int) {
            var added = 0
            for (track in list) {
                if (out.size >= limit || added >= max) return
                if (track.id.isBlank() || track.kind != TrackKind.MUSIC) continue
                if (track.isLocal) continue
                // A row saved from a broadcaster's stage is not the recording the mix is
                // made of (v2.0.2).
                if (dev.lelonio.square.velo.net.OfficialAudio.isBroadcastUpload(track)) continue
                // A backing track is not a song of the day (v2.14.4).
                if (dev.lelonio.square.velo.data.SettingsStore.excludesInstrumentalNow() &&
                    dev.lelonio.square.velo.net.OfficialAudio.isInstrumentalRow(track)
                ) continue
                if (blocked.blocks(track)) continue
                if (!seen.add(track.id)) continue
                out.add(track)
                added++
            }
        }

        // Loved songs first, the most loved at the top.
        val loved = if (profile != null && !profile.isEmpty) {
            favorites.sortedByDescending { profile.trackScore(it) }
        } else {
            favorites
        }
        add(loved, 8)
        // What was heard lately, newest first.
        add(recent.filter { it.kind == TrackKind.MUSIC }, 8)
        // Other songs from the artists the profile keeps returning to.
        val byArtist = if (profile != null && !profile.isEmpty) {
            val top = profile.topArtists(6).map { it.first }.toSet()
            artistSongs.filter { TasteProfile.normalize(it.artist) in top } +
                artistSongs.filter { TasteProfile.normalize(it.artist) !in top }
        } else {
            artistSongs
        }
        add(byArtist, 6)
        // A few new releases, so the mix still has something it has never played.
        add(newSongs, 5)

        // The day decides the order after the first two rows. The most loved song stays on
        // top: it is the mix's own opening, not a random pick.
        val head = out.take(2)
        val tail = out.drop(2)
        val shuffled = if (tail.size > 1) {
            val random = Random(key.hashCode())
            tail.shuffled(random)
        } else {
            tail
        }
        return ArtistDiversity.fill((head + shuffled).distinctBy { it.id }.take(limit), limit)
    }

    /**
     * The mixes the playlist page may list (v2.15.2).
     *
     * Only the day's own mix is offered here, and only while it has not been kept: a mix is
     * added to the library only when the listener presses 보관함에 저장, and that snapshot is
     * for that one day. Before this the page listed every generated mix (`12월 15일의 선곡`,
     * `12월 16일의 선곡`, …), so keeping one mix made every following day's mix look as if it
     * had been added to the library by itself.
     */
    fun listed(playlists: List<Playlist>, todayKey: String = key()): List<Playlist> {
        val today = playlists.firstOrNull { it.id == playlistId(todayKey) } ?: return emptyList()
        if (today.tracks.isEmpty()) return emptyList()
        val kept = playlists.any { it.sourceId == today.id }
        return if (kept) emptyList() else listOf(today)
    }

    /** The keys of the mixes that are older than [KEEP_DAYS], newest first among them. */
    fun stale(ids: List<String>, now: Long = System.currentTimeMillis(), keep: Int = KEEP_DAYS): Set<String> {
        val mixes = ids.filter { isMix(it) }.sortedDescending()
        return mixes.drop(keep).toSet()
    }
}
