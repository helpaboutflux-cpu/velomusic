package com.velomusic.app.net

import com.velomusic.app.data.Track

/**
 * The official recording of a song, as opposed to a recording of somebody performing it.
 *
 * YouTube search answers a title query with every upload of the song in its catalogue:
 * the artist's own audio ("… - Topic"), a music show stage, a fancam from the front row,
 * a concert cut, a festival stream, a choreography video. All of them match the title, so a
 * plain text match used to hand the live stage to the player - and the listener asked for
 * the song, not for that night's broadcast.
 *
 * The words below are the ones those uploads carry in their title or in the channel name.
 * A live album is a different matter and is not caught here: the markers are the ones that
 * only appear on a stage recording.
 *
 * Pure functions, so the rule can be checked in a unit test.
 */
object OfficialAudio {

    /** Words that only a stage, a broadcast or a fan recording puts in its title. */
    val stageWords = listOf(
        // Korean
        "라이브", "무대", "직캠", "콘서트", "페스티벌", "음악방송", "엠카운트다운",
        "뮤직뱅크", "인기가요", "음악중심", "쇼! 음악중심", "열린음악회", "스케치북",
        "킬링보이스", "리허설", "합동무대", "교차편집", "무대영상", "라이브클립", "본방",
        "컴백무대", "데뷔무대", "특집무대", "풀캠", "세로직캠", "4k직캠", "공연",
        // English
        "live", "live stage", "live clip", "live performance", "stage", "stages",
        "fancam", "fan cam", "full cam", "concert", "in concert", "performance",
        "m countdown", "mnet", "music bank", "inkigayo", "music core", "show music core",
        "studio choom", "killing voice", "it's live", "its live", "sketchbook",
        "festival", "tour", "world tour", "rehearsal", "soundcheck", "sound check",
        "comeback stage", "special stage", "stage mix", "dance practice",
        "choreography", "band live", "acoustic live", "live ver", "live version"
    )

    /** Channels that only ever post stage or broadcast footage. */
    val stageChannels = listOf(
        "kbs kpop", "kbskpop", "sbs kpop", "sbskpop", "mbckpop", "mbc kpop",
        "mnet", "m2", "studio choom", "it's live", "itslive", "dingo music",
        "killing voice", "엠넷", "kbs", "sbs", "mbc", "jtbc", "tvn"
    )

    /**
     * Words of the official audio upload: the same song, without the stage around it.
     */
    private val audioWords = listOf(
        "official audio", "audio only", "official music", "audio", "topic",
        "1thek", "official", "lyric"
    )

    /**
     * True when the channel is one of YouTube's own "artist - Topic" channels.
     *
     * YouTube builds one for every artist whose label delivered audio: the uploads are the
     * record itself, titled exactly as the catalogue titles it, with no camera and no
     * presenter. It is the one YouTube channel that is an "official 음원" rather than a
     * performance of one.
     */
    fun isTopicChannel(channel: String): Boolean {
        val c = channel.lowercase().trim().replace(" ", "")
        return c.endsWith("-topic") || c == "topic"
    }

    /**
     * A row that is the recording itself, for an artist page's song list.
     *
     * The channel is the whole test: an art track is uploaded by the artist's Topic channel
     * and nothing else. A video id is not asked for - a library row of the same recording is
     * just as much the song, and the channel is what says whose upload it is.
     */
    fun isOfficialArtTrack(track: Track): Boolean = isTopicChannel(track.artist)

    /** `\b` matching for latin words, plain containment for Korean. */
    private fun hasWord(haystack: String, word: String): Boolean = countWord(haystack, word) > 0

    private fun countWord(haystack: String, word: String): Int {
        if (word.isEmpty() || haystack.isEmpty()) return 0
        val latin = word.all { it.code < 128 }
        if (!latin) {
            var index = haystack.indexOf(word)
            var count = 0
            while (index >= 0) {
                count++
                index = haystack.indexOf(word, index + word.length)
            }
            return count
        }
        val escaped = Regex.escape(word)
        return Regex("(?<![a-z0-9])$escaped(?![a-z0-9])").findAll(haystack).count()
    }

    /**
     * True when this upload is a stage, a broadcast cut or a fan recording.
     *
     * [songTitle] is the song being looked for. A word that is part of the song's own name
     * ("Live Forever") says nothing about the upload and is not counted, so that song still
     * finds its official audio while a "Live Forever (Live)" stage is still recognised by
     * its stage marker.
     */
    fun isStage(title: String, channel: String = "", songTitle: String = ""): Boolean {
        val t = title.lowercase()
        val own = songTitle.lowercase()
        // A marker counts only when this upload has it more often than the song's own name:
        // "Live Forever" keeps its official audio, while "Live Forever (Live at Wembley)"
        // is still a stage.
        if (stageWords.any { countWord(t, it) > countWord(own, it) }) return true
        // A channel counts only when it is a broadcaster or a music show itself, never as a
        // fragment of another name, so a band called "Mnetal" is not thrown away with it.
        val c = channel.lowercase().replace(" ", "")
        return stageChannels.any { c == it.replace(" ", "") }
    }

    /**
     * Words that only a backing track, a karaoke file or a reworked upload puts in its
     * title. A voice-less version of the right song is the wrong answer to "play this song":
     * it matches the title perfectly and then plays an instrumental over it.
     */
    val instrumentalWords = listOf(
        // Korean
        "노래방", "반주", "가라오케", "연주", "연주곡", "미스터리", "코인노래방", "무반주",
        // English
        "instrumental", "instrumentals", "inst", "inst.", "off vocal", "offvocal",
        "no vocal", "no vocals", "backing track", "backing-track", "karaoke", "minus one",
        "mr", "m/r", "acapella", "a cappella", "nightcore", "sped up", "speed up",
        "slowed", "reverb", "8d audio", "8d", "bass boosted", "1hour", "1 hour", "loop"
    )

    /** Channels that only ever upload backing tracks or karaoke files. */
    private val instrumentalChannels = listOf(
        "노래방", "karaoke", "금영", "tj미디어", "tj 노래방", "sing king", "musicaro"
    )

    /**
     * True when this upload has no singing in it: a karaoke file, an instrumental, a
     * nightcore/slowed rework or an hour-long loop of the same song.
     *
     * A word that is part of the song's own name ("Instrumental Love") says nothing about
     * the upload and is not counted, the same rule [isStage] follows.
     */
    fun isInstrumental(title: String, channel: String = "", songTitle: String = ""): Boolean {
        val t = title.lowercase()
        val own = songTitle.lowercase()
        if (instrumentalWords.any { countWord(t, it) > countWord(own, it) }) return true
        val c = channel.lowercase()
        return instrumentalChannels.any { it -> c.contains(it) }
    }

    /** Words of a reworked version: the same song, arranged differently. */
    private val reworkWords = listOf(
        "remix", "리믹스", "mashup", "매시업", "edit", "acoustic", "어쿠스틱",
        "piano version", "piano ver", "오케스트라", "orchestral", "rearranged",
        "nightcore", "sped up", "slowed", "8d", "inst", "instrumental", "mr",
        "karaoke", "노래방", "반주", "cover", "커버", "1시간", "1 hour", "loop"
    )

    /**
     * True when this upload is the song arranged as something else: a remix, an acoustic or
     * piano version, a nightcore edit. It still matches the title (sometimes exactly), so a
     * plain title match happily plays it - which is what a listener means by "that is not
     * the song".
     */
    fun isRework(title: String, channel: String = "", songTitle: String = ""): Boolean {
        val t = title.lowercase()
        val own = songTitle.lowercase()
        return reworkWords.any { countWord(t, it) > countWord(own, it) }
    }

    /**
     * What this upload's title and channel are worth on top of a title match: a large
     * penalty for a stage or a rework, a bonus for the channels that carry the official
     * audio.
     */
    fun score(title: String, channel: String = "", songTitle: String = ""): Int {
        if (isStage(title, channel, songTitle)) return -90
        if (isInstrumental(title, channel, songTitle)) return -95
        val t = title.lowercase()
        val c = channel.lowercase()
        var score = 0
        if (c.endsWith("- topic")) score += 18
        if (audioWords.any { hasWord(t, it) }) score += 10
        if (c.contains("vevo")) score += 6
        // A remix or an acoustic version is the right song with the wrong arrangement:
        // playable, but never ahead of the recording the catalogue row describes.
        if (isRework(title, channel, songTitle)) score -= 22
        return score
    }

    /** Convenience for a candidate row of [song]. */
    fun trackScore(track: Track, song: Track? = null): Int =
        score(track.title, track.artist, song?.title.orEmpty())
}
