package dev.lelonio.square.velo.net

import dev.lelonio.square.velo.data.Track

/**
 * Keeps the recommendation queue to real, single songs.
 *
 * A "related" list from YouTube is full of one-hour compilations, "playlist" uploads and the
 * same song re-uploaded as lyric videos, covers and loops. Played after a song they turn the
 * player into a playlist of collections, so every candidate is checked here: its length, its
 * title, and whether it is in fact the song that is already playing.
 *
 * Pure functions only, so the rules can be checked in a unit test.
 */
object RadioFilter {

    /** Shorter than this is a teaser or a short. */
    const val MIN_SECONDS = 45L

    /** Longer than this is a collection, a loop or an album upload. */
    const val MAX_SECONDS = 480L

    /** Words that mark a collection rather than a single song. */
    val longFormWords = listOf(
        "playlist", "play list", "플리", "플레이리스트", "모음", "모음집", "연속듣기", "연속재생",
        "full album", "fullalbum", "compilation", "nonstop", "논스톱", "hour", "hours",
        "1시간", "2시간", "3시간", "4시간", "5시간", "6시간", "8시간", "10시간",
        "mix", "메들리", "medley", "1hour", "workout", "공부할 때", "잠잘 때 듣는"
    )

    /** Noise that says nothing about which song the upload is. */
    private val noiseWords = listOf(
        "official", "video", "mv", "m/v", "lyric", "lyrics", "가사", "audio", "뮤직비디오",
        "performance", "live", "cover", "커버", "remastered", "remaster", "ver", "version",
        "full ver", "hd", "4k", "color coded", "한글 자막", "자막"
    )

    private val bracket = Regex("[（(\\[【][^)）\\]】]*[)）\\]】]")
    private val timeCount = Regex("\\d+\\s*시간")

    /**
     * A title is long-form when it names a collection or a running time. "시간" on its own is
     * not enough (a song can be called 시간); it has to be a count like 5시간, or sit next to
     * another collection word.
     */
    fun isLongFormTitle(title: String): Boolean {
        val t = title.lowercase()
        if (t.isBlank()) return false
        if (longFormWords.any { w -> w != "시간" && t.contains(w) }) return true
        if (timeCount.containsMatchIn(t)) return true
        return t.contains("시간") && listOf("모음", "플리", "연속", "playlist").any { t.contains(it) }
    }

    /**
     * One singer, written the same way everywhere: the credit after `feat.` is not part of
     * the name, and spacing, case and a leading `the` do not make a different artist.
     */
    fun artistKey(raw: String?): String {
        val base = raw.orEmpty()
            .substringBefore("feat.", raw.orEmpty())
            .substringBefore("Feat.", raw.orEmpty())
            .substringBefore(" FEAT", raw.orEmpty())
            .substringBefore('&')
            .substringBefore(',')
        return dev.lelonio.square.velo.data.TasteProfile.normalize(base)
            .removePrefix("the ")
            .trim()
    }

    /** Unknown lengths (0) are kept: a missing number is not proof of a long video. */
    fun durationFits(durationSec: Long): Boolean =
        durationSec <= 0L || durationSec in MIN_SECONDS..MAX_SECONDS

    /** The title with brackets, upload noise and punctuation stripped, for comparison. */
    fun normalizeTitle(raw: String): String {
        var s = bracket.replace(raw, " ")
        val lower = s.lowercase()
        var cleaned = StringBuilder()
        var index = 0
        while (index < lower.length) {
            val cut = noiseWords
                .map { it to lower.indexOf(it, index) }
                .filter { it.second >= 0 }
                .minByOrNull { it.second }
            if (cut == null) {
                cleaned.append(lower.substring(index))
                break
            }
            cleaned.append(lower.substring(index, cut.second))
            index = cut.second + cut.first.length
        }
        s = cleaned.toString()
        return s.replace(Regex("[^0-9a-z가-힣]"), "")
    }

    /**
     * Whether a candidate is the same song as what is playing: the same core title, or one
     * title swallowing the other (a lyric video of the same track), or the current title
     * sitting inside a longer upload's name.
     */
    fun isSameSong(candidate: Track, current: Track): Boolean {
        if (candidate.id == current.id) return true
        if (sharesCore(candidate.title, current.title)) return true
        // The title without upload noise ("Official", "Lyric", brackets) is the song's own
        // name; two uploads that agree there are the same record.
        val a = normalizeTitle(candidate.title)
        val b = normalizeTitle(current.title)
        if (a.isNotEmpty() && a == b) return true
        if (sharesCore(a, b)) return true
        // Brackets often hold the song's second name ("Sunset Glow (붉은 노을)"); stripping
        // them loses one of the two names, so the whole title is compared as well.
        return sharesCore(looseTitle(candidate.title), looseTitle(current.title))
    }

    private fun sharesCore(a: String, b: String): Boolean {
        if (a.isEmpty() || b.isEmpty()) return false
        if (a == b) return true
        val shorter = if (a.length <= b.length) a else b
        val longer = if (a.length <= b.length) b else a
        // Two or three letters in common is a coincidence; four is a shared name.
        return shorter.length >= 4 && longer.contains(shorter)
    }

    /** Letters and digits only, with bracketed second names kept. */
    private fun looseTitle(raw: String): String =
        raw.lowercase().replace(Regex("[^0-9a-z가-힣]"), "").replace("officialvideo", "")
            .replace("lyrics", "")

    /** One candidate, against the song that is playing. */
    fun keeps(candidate: Track, current: Track): Boolean {
        if (candidate.id.isBlank()) return false
        // Only a real video id or a file on this device can be handed to the player.
        if (!candidate.isLocal && candidate.id.length != 11) return false
        if (!durationFits(candidate.durationSec)) return false
        if (isLongFormTitle(candidate.title)) return false
        // A live stage, a fancam, a cover, a remix or a backing track is the same song, but
        // not the recording: a music queue never continues with one. Every music row has to
        // be the official recording of its own song (v2.0.2).
        if (candidate.kind == dev.lelonio.square.velo.data.TrackKind.MUSIC &&
            !OfficialAudio.isOfficialRecording(candidate, current.title)
        ) return false
        if (isSameSong(candidate, current)) return false
        return true
    }

    /** The filtered, de-duplicated list, in source order. */
    fun filter(candidates: List<Track>, current: Track, limit: Int = 20): List<Track> {
        val out = ArrayList<Track>(limit)
        for (candidate in candidates) {
            if (out.size >= limit) break
            if (!keeps(candidate, current)) continue
            if (out.any { isSameSong(candidate, it) }) continue
            out.add(candidate)
        }
        return out
    }
}
