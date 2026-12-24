package com.velomusic.app.net

import com.velomusic.app.data.Track
import com.velomusic.app.data.TrackKind

/**
 * The official recording of a song, as opposed to a recording of somebody performing it.
 *
 * YouTube search answers a title query with every upload of the song in its catalogue:
 * the artist's own audio ("… - Topic"), a music show stage, a fancam from the front row,
 * a concert cut, a festival stream, a choreography video. All of them match the title, so a
 * plain text match used to hand the live stage to the player - and the listener asked for
 * the song, not for that night's broadcast.
 *
 * Two gates live here:
 *
 *  - [isStage] / [isInstrumental] / [isRework] say what an upload is *not*: a performance,
 *    a backing track, a re-arrangement, a cover.
 *  - [isOfficialMusic] is the positive test the app now searches by: the uploaded recording
 *    itself - a YouTube Music catalogue row, an artist's `- Topic` channel, the label's own
 *    official audio/video upload, or the artist's channel - and nothing else. A row that no
 *    source can vouch for is not played at all, because the alternative is a live stage.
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
        "컴백무대", "데뷔무대", "특집무대", "풀캠", "세로직캠", "4k직캠", "공연", "앵콜",
        "열창", "현장", "생방송", "무대풀버전", "라이브영상", "라이브버전", "라이브 무대",
        "리무진서비스", "더 시즌즈", "유희열", "이무진", "딘딘", "밴드라이브",
        // v1.1.8: the audition / music-show clips that are a broadcast stage, and the words
        // of a cover ("원곡"). A lyric upload titled with one of these show names is exempted
        // in [isLyricAudioVideo] - the listener asked for "[고등래퍼 3]ㅣLyrics/가사".
        "스테이지", "쇼미더머니", "고등래퍼", "불후의 명곡", "콘서트7080", "콘서트 7080",
        "팀대항전", "본선", "원곡",
        // 2.14.4: the shows that publish a performance as their whole channel, and the
        // Korean spellings of the ones the app only knew in English. A cover of "체포하겠어"
        // from one of these is the performance the listener did not ask for.
        "잇츠라이브", "릴레이댄스", "릴레이 댄스", "스튜디오춤", "스튜디오 춤", "퍼포먼스",
        "안무", "안무영상", "댄스커버", "댄스 커버", "춤영상", "라이브음원", "라이브 음원",
        "음원라이브", "라이브클립영상", "자체제작", "쇼케이스", "쇼케이스무대", "데뷔쇼",
        "라이브 세션", "livesession", "live set", "live video", "live audio", "live ver",
        "performance video", "official live", "selfcam", "self cam", "choreo", "dance cover",
        "killing verse", "릴레이댄스", "itsslive", "itslive", "1thek live", "open mic",
        "radio live", "band version", "밴드 버전", "버스킹", "busking", "street performance",
        // English
        "live", "live stage", "live clip", "live performance", "stage", "stages",
        "fancam", "fan cam", "full cam", "concert", "in concert", "performance",
        "m countdown", "mnet", "music bank", "inkigayo", "music core", "show music core",
        "studio choom", "killing voice", "it's live", "its live", "sketchbook",
        "festival", "tour", "world tour", "rehearsal", "soundcheck", "sound check",
        "comeback stage", "special stage", "stage mix", "dance practice",
        "choreography", "band live", "acoustic live", "live ver", "live version",
        "live at", "live from", "live in", "encore", "on stage", "mr removed",
        "tiny desk", "the seasons", "npr", "1thek live", "live session", "session",
        // v1.1.8: show names (English) that mark a broadcast stage clip.
        "smtm", "show me the money", "schoolrapper", "school rapper", "immortal songs",
        "kcon", "korea on stage",
        // v1.1.7: the choreography clips an artist channel uploads beside the song ("Dance
        // Video", "Dance Practice", "Mirrored", "for ONCE Ver."). They are not the recording
        // and must not win the official-source pick over the label's own M/V (What Is Love).
        "dance video", "dance ver", "dance version", "dance practice", "dance performance",
        "dance guide", "choreography video", "mirrored", "for once ver", "performance video",
        // v1.1.9: the listener's report - official audio replaced too often by a YouTube live /
        // variety stage. The shows and channels below publish a performance, not the song.
        "리무진서비스", "잇츠라이브", "it's live", "킬링보이스", "killing voice", "딩고", "dingo",
        "더 시즌즈", "the seasons", "유희열", "스케치북", "온스테이지", "onstage",
        "the first take", "first take", "tiny desk", "npr music", "페스티벌", "festival",
        "콘서트", "concert", "직캠", "fancam", "쇼케이스", "showcase", "앵콜", "encore",
        "떼창", "열창", "무대", "방송", "m countdown", "엠카", "뮤직뱅크", "music bank",
        "인기가요", "inkigayo", "음악중심", "music core", "불후의 명곡", "복면가왕",
        "비긴어게인", "begin again", "노래자랑", "열린음악회", "가요대전", "가요대축제",
        "멜론뮤직어워드", "mma", "mama", "골든디스크"
    )

    /** Channels that only ever post stage or broadcast footage. */
    val stageChannels = listOf(
        "kbs kpop", "kbskpop", "sbs kpop", "sbskpop", "mbckpop", "mbc kpop",
        "mnet", "m2", "studio choom", "it's live", "itslive", "dingo music",
        "killing voice", "엠넷", "kbs", "sbs", "mbc", "jtbc", "tvn"
    )

    /**
     * Names of shows whose whole upload is a performance, matched inside a longer channel
     * name ("MBCkpop", "KBS Kpop", "NPR Music", "리무진서비스"). Long enough not to be a
     * fragment of an artist's name.
     */
    private val stageChannelFragments = listOf(
        "killingvoice", "itslive", "studiochoom", "dingomusic", "리무진서비스",
        "theseasons", "더시즌즈", "tinydesk", "nprmusic", "mcountdown", "musicbank",
        "inkigayo", "musiccore", "sketchbook", "열린음악회",
        // 2.14.4: the Korean spellings of the shows above, and the dance channels.
        "잇츠라이브", "릴레이댄스", "스튜디오춤", "안무", "버스킹",
        // v1.1.9: the variety / live channels the listener reported as live stages.
        "dingo", "딩고", "온스테이지", "onstage", "firsttake", "thefirsttake", "킬링보이스",
        "복면가왕", "비긴어게인", "beginafter", "가요대전", "가요대축제", "골든디스크",
        "멜론뮤직어워드"
    )

    /**
     * Words of the official audio upload: the same song, without the stage around it.
     */
    /**
     * Words that mark an upload as the song's music video rather than its audio (v2.15.5).
     *
     * The listener heard a music video where the official recording belonged ("공식음원이
     * 아니라 뮤직비디오 음원이 나와"): a label's "Official Video" on VEVO carries the same
     * title and artist as the audio and used to sit a bonus above a YouTube Music row that
     * had none. A music video is still the song, so it stays a valid last resort, but it
     * never ranks ahead of the audio.
     */
    private val musicVideoWords = listOf(
        "m/v", "mv", "official video", "official mv", "official m/v",
        "music video", "official music video", "뮤직비디오"
    )

    private val audioWords = listOf(
        "official audio", "audio only", "official music", "audio", "topic",
        "1thek", "official", "lyric"
    )

    /** Words a label's own upload of a song carries: the audio, or the music video. */
    private val officialTitleWords = listOf(
        "official audio", "audio only", "official video", "official music video",
        "official mv", "official m/v", "music video", "official lyric video",
        "lyric video", "audio", "official"
    )

    /**
     * Channels that publish the labels' own uploads: the Korean distributors and the big
     * agencies. An upload from one of them is the release, not a fan's copy.
     */
    private val officialChannels = listOf(
        "1thek", "원더케이", "hybe labels", "bighit", "smtown", "sm entertainment",
        "jyp entertainment", "yg entertainment", "stone music", "stonemusic",
        "kakao entertainment", "kakaom", "genie music", "geniemusic", "melon",
        "vlending", "starship", "cube entertainment", "fnc entertainment", "pledis",
        "ador", "source music", "kq entertainment", "wm entertainment", "rbw",
        "jellyfish entertainment", "woollim", "dsp media", "브랜뉴뮤직", "rbw inc"
    )

    /** Words that say the upload is not a song at all: a clip about the song. */
    private val nonMusicWords = listOf(
        "reaction", "리액션", "reacts", "teaser", "티저", "예고", "vlog", "브이로그",
        "interview", "인터뷰", "behind", "비하인드", "making film", "메이킹",
        "talk", "토크", "예능", "news", "뉴스", "review", "리뷰", "해설", "commentary",
        "unboxing", "언박싱", "tutorial", "강의", "lesson", "how to play", "악보"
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

    /**
     * v1.1.4 — the YouTube Music catalogue's own track kind, which outranks title wording.
     *
     * `musicVideoType` says what the catalogue row actually is: `MUSIC_VIDEO_TYPE_ATV` (and
     * a plain `MUSIC_AUDIO` kind) is the released Art Track / official audio itself, while
     * `MUSIC_VIDEO_TYPE_OMV` is the official music video. Before this the row's title was
     * the only witness — a catalogue music video usually has no "MV" in its title — so an
     * OMV could be ranked at the same tier as the ATV and even beat it on score.
     */
    fun isArtTrackType(videoType: String?): Boolean {
        val v = videoType?.uppercase().orEmpty()
        if (v.isEmpty()) return false
        if (v.contains("OMV")) return false
        return v.contains("ATV") || v.contains("AUDIO")
    }

    /** True when the catalogue row is an official music video (OMV). */
    fun isMusicVideoType(videoType: String?): Boolean {
        val v = videoType?.uppercase().orEmpty()
        return v.isNotEmpty() && v.contains("OMV")
    }

    /** The catalogue row is an Art Track / official audio by its own video type. */
    fun isArtTrackRow(track: Track): Boolean = isArtTrackType(track.videoType)

    /** The row is a music video by its own video type or by words in its title. */
    fun isMusicVideoRow(track: Track, songTitle: String = ""): Boolean =
        isMusicVideoType(track.videoType) || isMusicVideo(track.title.takeIf { it.isNotBlank() } ?: track.uploadTitle.orEmpty(), songTitle)

    /**
     * v1.1.4: the source tier of a whole catalogue row, so the row's own video type counts.
     *
     *  - an Art Track (`MUSIC_VIDEO_TYPE_ATV` / `MUSIC_AUDIO`) is the released recording: tier 0;
     *  - an official music video (`MUSIC_VIDEO_TYPE_OMV`) is never tier 0 — it is the video of
     *    the song, at best tier 1;
     *  - everything else keeps the title/channel tier of [sourceTier].
     */
    fun sourceTierOf(track: Track, channel: String, artist: String = ""): Int {
        if (isArtTrackRow(track)) return 0
        val base = sourceTier(track.title, channel, artist)
        return if (isMusicVideoType(track.videoType)) maxOf(base, 1) else base
    }

    /** `\b` matching for latin words, plain containment for Korean. */
    private fun hasWord(haystack: String, word: String): Boolean = countWord(haystack, word) > 0

    /**
     * Every latin word of the lists above, compiled once (v2.14.9).
     *
     * [countWord] used to build a fresh `Regex` for every latin word it was asked about, so
     * judging one row against the gate compiled a hundred patterns and a re-entry that
     * walked the whole home spent most of the main thread there. The patterns are constant
     * for the life of the process, so they are built once and looked up by word.
     */
    private val latinWordRegex: Map<String, Regex> by lazy {
        val words = ArrayList<String>(256)
        words.addAll(stageWords)
        words.addAll(audioWords)
        words.addAll(officialTitleWords)
        words.addAll(nonMusicWords)
        words.addAll(instrumentalWords)
        words.addAll(reworkWords)
        words.addAll(localizedWords)
        words.addAll(musicVideoWords)
        words.add("mr")
        val out = HashMap<String, Regex>(words.size * 2)
        for (word in words) {
            if (word.isNotEmpty() && word.all { it.code < 128 }) {
                out[word] = Regex("(?<![a-z0-9])${Regex.escape(word)}(?![a-z0-9])")
            }
        }
        out
    }

    /**
     * The gate's answers, remembered by the row they were asked about (v2.14.9).
     *
     * The same upload is judged again and again - every stage of a home load, every quick
     * pick, every re-entry - and its title and channel never change. A bounded map keeps the
     * answer so the rules only ever run once per row in the life of the process.
     */
    private const val MEMO_LIMIT = 4096
    private val instrumentalRowMemo = java.util.concurrent.ConcurrentHashMap<String, Boolean>()
    private val officialMusicMemo = java.util.concurrent.ConcurrentHashMap<String, Boolean>()

    private fun memoKey(title: String, channel: String, artist: String, songTitle: String = ""): String =
        buildString(title.length + channel.length + artist.length + songTitle.length + 4) {
            append(title).append('\u0001').append(channel).append('\u0001').append(artist)
            if (songTitle.isNotEmpty()) append('\u0001').append(songTitle)
        }

    private fun memoized(
        map: java.util.concurrent.ConcurrentHashMap<String, Boolean>,
        key: String,
        compute: () -> Boolean
    ): Boolean {
        map[key]?.let { return it }
        val value = compute()
        if (map.size >= MEMO_LIMIT) map.clear()
        map[key] = value
        return value
    }

    /** How many answers the two memos hold (for the unit tests). */
    internal fun memoSizeForTest(): Int = instrumentalRowMemo.size + officialMusicMemo.size

    internal fun clearMemoForTest() {
        instrumentalRowMemo.clear()
        officialMusicMemo.clear()
    }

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
        val regex = latinWordRegex[word]
            ?: Regex("(?<![a-z0-9])${Regex.escape(word)}(?![a-z0-9])")
        return regex.findAll(haystack).count()
    }

    // The other patterns the rules below used to build on every call (v2.14.9).
    private val kanaRegex = Regex("[\\u3040-\\u309F\\u30A0-\\u30FF]")
    private val nonAlnumUnicode = Regex("[^\\p{L}\\p{N}]")
    private val nonAlnumAscii = Regex("[^0-9a-z]")
    private val albumNoise = Regex("\\b(ep|single|album|mini|the|repackaged?|remaster(ed)?|deluxe|edition|version|ver)\\b")
    private val hangulRun = Regex("[\\uAC00-\\uD7A3]+")
    private val latinRun = Regex("[A-Za-z]+")
    private val remarksKey = Regex("\\([^)]*\\)|\\[[^\\]]*\\]|【[^】]*】")
    private val topicTail = Regex("\\s+-\\s*topic$")
    private val topicTailAny = Regex("\\s*-\\s*topic$", RegexOption.IGNORE_CASE)
    private val officialTail = Regex("\\s+(official|music|vevo)$")
    private val nameClean = Regex("[^0-9a-z가-힣\\u3040-\\u30FF\\u4E00-\\u9FFF]")
    private val nameRemarks = Regex("\\([^)]*\\)|\\[[^]]*]|【[^】]*】")
    private val wordTokens = Regex("[0-9a-z가-힣]{2,}")

    /** True when a channel is one of the broadcaster or music-show channels. */
    fun isStageChannel(channel: String): Boolean {
        val c = channel.lowercase().replace(" ", "")
        if (c.isEmpty()) return false
        if (stageChannels.any { c == it.replace(" ", "") }) return true
        return stageChannelFragments.any { c.contains(it) }
    }

    /**
     * Whether this row is a backing track, an instrumental or a karaoke file (v2.14.4).
     *
     * The title is judged against itself, so a song that is called "Instrumental Love" keeps
     * its own recording; the uploader stands in when the source knew it. Used by the shelves
     * and the radio to leave them out of a recommendation.
     */
    fun isInstrumentalRow(row: Track): Boolean {
        if (row.isLocal) return false
        val channel = row.sourceChannel ?: row.artist
        val key = memoKey(row.title, channel, row.artist)
        return memoized(instrumentalRowMemo, key) {
            isInstrumental(row.title, channel, "")
        }
    }

    /**
     * How much an upload can be vouched for as the recording itself (v2.14.4).
     *
     * 0 is the label's own recording: a YouTube Music catalogue row (no channel at all),
     * an artist's `- Topic` channel, an upload that says it is the audio, or a distributor's
     * channel. 1 is an official video of the song ("Official MV", a label's channel, the
     * artist's own channel). 2 is anything else that still passed the gate.
     *
     * The ranking exists because passing the gate is not the same as being the recording: a
     * live clip on the artist's own channel carries no stage word in its title when it is
     * named after the song, so it passes - and it scored above the plain audio of another
     * upload. The listener's report ("체포하겠어가 또 유튜브에서 라이브음원으로 불러오잖아",
     * 2026-12-11) is that case.
     */
    fun sourceTier(title: String, channel: String, artist: String = ""): Int {
        if (channel.isBlank()) return 0
        if (isTopicChannel(channel)) return 0
        // v2.15.7: the words "official audio" on the title are the artist's or the label's
        // claim to make. Anybody else's channel putting them on a same-title song (G-DRAGON's
        // "HOME SWEET HOME (Official Audio)" for 빌런의 앨범's "Home Sweet Home") used to take
        // tier 0 and beat the song's own upload on the tier alone, whatever its score.
        if (ownedAudio(title, channel, artist)) return 0
        val c = channel.lowercase().replace(" ", "")
        // A VEVO or distributor upload that is not the audio is the song's video: tier 1
        // (v2.15.5). The audio-titled upload already returned 0 above.
        if (c.contains("vevo")) return 1
        if (isLabelChannel(channel)) return 1
        val t = title.lowercase()
        if (officialTitleWords.any { hasWord(t, it) }) return 1
        if (channelIsArtist(channel, artist)) return 1
        return 2
    }

    /** True when the uploader is one of the labels and distributors that release songs. */
    fun isLabelChannel(channel: String): Boolean {
        val c = channel.lowercase().replace(" ", "")
        if (c.isEmpty()) return false
        return officialChannels.any { c.contains(it.replace(" ", "")) }
    }

    /**
     * True when this upload is the recording itself *and* its uploader may claim so: the
     * song's own channel, an artist's `- Topic` channel, a label/distributor, or a YouTube
     * Music catalogue row (no channel). A same-title upload by another artist's channel
     * does not become the official audio because its title says so (v2.15.7).
     */
    fun ownedAudio(title: String, channel: String, artist: String = ""): Boolean {
        if (channel.isBlank() || isTopicChannel(channel)) return true
        if (!channelIsArtist(channel, artist) && !isLabelChannel(channel)) return false
        return isOfficialAudio(title, channel, "")
    }

    /**
     * True when the upload's title names it as the song's music video ("M/V", "MV",
     * "Official Video", "Music Video", "뮤직비디오", …). A marker that is part of the
     * song's own title does not count.
     */
    fun isMusicVideo(title: String, songTitle: String = ""): Boolean {
        val t = title.lowercase()
        val own = songTitle.lowercase()
        return musicVideoWords.any { countWord(t, it) > countWord(own, it) }
    }

    /**
     * True when this upload is the same song in another language (v2.14.4).
     *
     * [isLocalized] reads the words a release puts in its title ("Japanese Ver."). Two more
     * things say the same: an album that is the Japanese release ("Haru Haru - Japanese
     * Version"), and kana in the title or the album - a Japanese rendition of a Korean song is
     * written in kana even when it carries no English tag at all. A song whose own name is in
     * kana keeps its recording, exactly as [isLocalized] protects a song called "Japanese".
     */
    fun isForeignVersion(title: String, album: String = "", songTitle: String = ""): Boolean {
        if (isLocalized(title, songTitle)) return true
        val kana = kanaRegex
        val songKana = songTitle.isNotEmpty() && kana.containsMatchIn(songTitle)
        if (!songKana && kana.containsMatchIn(title)) return true
        if (songTitle.isBlank() || isLocalized(songTitle)) return false
        val tag = album.lowercase()
        if (tag.isBlank()) return false
        if (!songKana && kana.containsMatchIn(album)) return true
        return localizedWords.any { countWord(tag, it) > 0 }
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
        return isStageChannel(channel)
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
        // "mr" alone used to be here as a word, and it caught every song whose title starts
        // with the honorific: "Mr. Brightside", "Mr. Chu", "Mr. Taxi" were dropped from search
        // as backing tracks (v2.14.0). The bracket tag "(MR)" is still backing - see
        // [bracketBackingTag] - and so are the forms that name a removed vocal.
        "mr removed", "mr제거", "mr 제거", "m/r removed",
        "acapella", "a cappella", "nightcore", "sped up", "speed up",
        "slowed", "reverb", "8d audio", "8d", "bass boosted", "1hour", "1 hour", "1시간",
        "loop", "연속듣기", "연속재생"
    )

    /**
     * "(MR)", "[MR]", "(M/R)": the tag a backing upload puts in brackets.
     *
     * The word alone is not enough, because "Mr. Brightside" is a song. A bracket around it is
     * the tag, so the Korean release's "내꺼 하는 법 (MR)" is still a backing track while the
     * honorific never is (v2.14.0).
     */
    private val bracketBackingTag = Regex("""[(\[【]\s*(mr|m/r)\s*[)\]】]""", RegexOption.IGNORE_CASE)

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
        if (bracketBackingTag.containsMatchIn(t) && countWord(t, "mr") > countWord(own, "mr")) return true
        val c = channel.lowercase()
        return instrumentalChannels.any { it -> c.contains(it) }
    }

    /** Words of a reworked version: the same song, arranged differently. */
    private val reworkWords = listOf(
        "remix", "리믹스", "mashup", "매시업", "edit", "acoustic", "어쿠스틱",
        "piano version", "piano ver", "오케스트라", "orchestral", "rearranged",
        "nightcore", "sped up", "slowed", "8d", "inst", "instrumental",
        "karaoke", "노래방", "반주", "cover", "커버", "리메이크", "1시간", "1 hour", "loop"
    )

    /**
     * True when this upload is the song arranged as something else: a remix, an acoustic or
     * piano version, a nightcore edit, a cover. It still matches the title (sometimes
     * exactly), so a plain title match happily plays it - which is what a listener means by
     * "that is not the song".
     */
    fun isRework(title: String, channel: String = "", songTitle: String = ""): Boolean {
        val t = title.lowercase()
        val own = songTitle.lowercase()
        return reworkWords.any { countWord(t, it) > countWord(own, it) }
    }

    /**
     * v1.1.10: true when the song's own title already names a version — Remix, Acoustic,
     * Live, Inst., Instrumental, Slowed, Sped Up, Edit, Nightcore…
     *
     * The listener asked for that version ("Luo Lei (Douyin Remix)"), so the same word in
     * an upload of it is the song's own name, not an extra version to block. A word the song
     * title does not have ("… (Slowed)", "… (Live)" for a studio song) is still blocked by
     * [isRework]/[isStage]/[isInstrumental]'s own count comparison.
     */
    fun isVersionTitled(songTitle: String): Boolean {
        if (songTitle.isBlank()) return false
        val own = songTitle.lowercase()
        return (reworkWords + stageWords + instrumentalWords).any { countWord(own, it) > 0 }
    }

    /**
     * v1.1.10: whether [candidate] may stand in for a version-titled [song] even though it
     * is not an official upload.
     *
     * A Douyin remix or a live take is carried on YouTube mostly by re-uploads, never by a
     * Topic channel. For such a song the upload is accepted when it is the same recording:
     * it adds no version word the song does not have, names the artist, states the song's
     * own title, is not low quality and is the song's length. "Luo Lei (Douyin Remix)" finds
     * "Luo Lei (Douyin Remix) - DJ XS …", while a slowed/sped-up/cover/stage of the remix is
     * still refused.
     */
    fun allowsVersionUpload(song: Track, candidate: Track): Boolean {
        if (!isVersionTitled(song.title)) return false
        val title = candidate.title.ifBlank { candidate.uploadTitle.orEmpty() }
        if (title.isBlank()) return false
        if (isLowQualityUpload(title)) return false
        if (isStage(title, "", song.title)) return false
        if (isInstrumental(title, "", song.title)) return false
        if (isRework(title, "", song.title)) return false
        if (isNonMusic(title, song.title)) return false
        if (candidate.durationSec > 0L && song.durationSec > 0L &&
            kotlin.math.abs(candidate.durationSec - song.durationSec) > 25L
        ) return false
        if (!titleNamesArtist(song.artist, title)) return false
        return titleRelation(song.title, title) != TitleRelation.NONE
    }

    /**
     * True when the upload is a clip about the song rather than the song: a reaction, a
     * teaser, an interview, a vlog. These match a title exactly as often as a stage does.
     */
    fun isNonMusic(title: String, songTitle: String = ""): Boolean {
        val t = title.lowercase()
        val own = songTitle.lowercase()
        return nonMusicWords.any { countWord(t, it) > countWord(own, it) }
    }

    /**
     * Words that say an upload is the same song in another language.
     *
     * A Korean group releases its song again in Japanese, and YouTube carries both under
     * nearly the same title. Searching for the Korean BAD used to play the Japanese
     * recording: the title matched, the artist matched, and nothing said which of the two
     * was asked for (v2.8.0). The original is the answer unless the listener asked for the
     * other one.
     */
    val localizedWords = listOf(
        // English / romanised
        "japanese", "japanese ver", "japanese version", "japanese edition", "japan ver",
        "japan version", "jp ver", "jp version", "jpn ver", "jpn version", "jp",
        "english ver", "english version", "english edition", "chinese ver",
        "chinese version", "chinese edition", "spanish ver", "spanish version",
        "korean ver", "korean version", "korean edition",
        // Japanese
        "日本語", "日本語版", "日本語バージョン", "ジャパン", "日本版",
        // Korean
        "일본어", "일본어버전", "일본판", "일본어판", "영어버전", "중국어버전", "한국어버전"
    )

    /**
     * True when this title names another-language version of [songTitle].
     *
     * A word that is part of the song's own name is not counted, exactly as [isStage]
     * does, so a song actually called "Japanese" keeps its own recording.
     */
    fun isLocalized(title: String, songTitle: String = ""): Boolean {
        val t = title.lowercase()
        val own = songTitle.lowercase()
        return localizedWords.any { countWord(t, it) > countWord(own, it) }
    }

    // ------------------------------------------------------------------
    // The same name in another script (v2.14.7)
    // ------------------------------------------------------------------

    /**
     * Hangul read as Revised Romanisation, letter by letter.
     *
     * It is what lets one song's two spellings meet: the store names the Korean recording
     * "Haru Haru" and the Korean catalogue names it "하루하루", and before this the two
     * were different songs to every comparison in the app (v2.14.7). The letter-by-letter
     * form is the one the catalogue's own romanisation uses for these titles; the sound
     * changes that Revised Romanisation applies between syllables are left out on purpose,
     * because a title is matched, not pronounced.
     */
    private val choseong = arrayOf(
        "g", "kk", "n", "d", "tt", "r", "m", "b", "pp", "s", "ss", "", "j", "jj",
        "ch", "k", "t", "p", "h"
    )

    private val jungseong = arrayOf(
        "a", "ae", "ya", "yae", "eo", "e", "yeo", "ye", "o", "wa", "wae", "oe",
        "yo", "u", "wo", "we", "wi", "yu", "eu", "ui", "i"
    )

    private val jongseong = arrayOf(
        "", "k", "k", "k", "n", "n", "n", "t", "l", "k", "m", "l", "l", "p",
        "l", "m", "p", "p", "t", "t", "ng", "t", "t", "k", "t", "p", "t", "t"
    ) // 28 entries: index 27 is final ㅎ (좋, 놓, 않…), which used to index past the array (v1.1.4)

    /** [text] with its Hangul syllables written in Latin letters; other letters untouched. */
    fun romanize(text: String): String {
        if (text.isEmpty()) return text
        val out = StringBuilder(text.length + 8)
        for (ch in text) {
            val s = ch.code
            if (s in 0xAC00..0xD7A3) {
                val i = s - 0xAC00
                out.append(choseong[i / 588])
                out.append(jungseong[(i % 588) / 28])
                out.append(jongseong[i % 28])
            } else {
                out.append(ch)
            }
        }
        return out.toString()
    }

    /**
     * A title as letters and digits alone, with Hangul read as Latin (v2.14.7).
     *
     * "하루하루", "Haru Haru" and "하루하루 (Haru Haru)" all start from "haruharu" here,
     * which is the whole of the fix: the Korean original is an exact match for the name the
     * store gave it, and a title that spells the name twice is only a longer match. The
     * caller has already taken the remarks and the upload's own words out of the title.
     */
    fun titleShape(title: String): String =
        // Every script's letters stay (a Japanese title is still a title); Hangul has already
        // become Latin above, so this only takes the spacing and the punctuation out.
        romanize(title.lowercase()).replace(nonAlnumUnicode, "")

    /**
     * An album's name as a release's name: "Stand Up - EP", "Stand Up - 3rd Mini Album" and
     * "Stand Up" are the same release (v2.14.7).
     *
     * The album is the second witness that two uploads are the same song's recording: the
     * Korean 하루하루 is on "Stand Up" and the Japanese rendition the catalogue files under
     * "ALIVE", with titles that are the same words either way.
     */
    fun albumShape(album: String?): String {
        if (album.isNullOrBlank()) return ""
        var a = remarks.replace(album.lowercase(), " ")
        a = a.replace(albumNoise, " ")
        return romanize(a).replace(nonAlnumUnicode, "")
    }

    private val remarks = Regex("""\([^)]*\)|\[[^\]]*\]|【[^】]*】""")

    /**
     * True when this title spells the song's own name twice, once in Hangul and once in
     * Latin (v2.14.7).
     *
     * That is the shape YouTube Music gives the Japanese release of a Korean song - the
     * rendition of 하루하루 is listed as "하루하루 Haru Haru" - so its title carries no word
     * [isLocalized] recognises, no kana, and a Korean album name. Nothing in the metadata
     * says "another language"; the duplicate spelling is the one thing it does say. A song
     * whose own name is already mixed keeps its recording (the question cannot be asked of
     * it), and a single-script title is never this.
     */
    fun isBilingualTitle(title: String, songTitle: String = ""): Boolean {
        if (title.isBlank() || songTitle.isBlank()) return false
        val songHangul = songTitle.any { it in '\uAC00'..'\uD7A3' }
        val songLatin = songTitle.any { it in 'a'..'z' || it in 'A'..'Z' }
        // The song's name is in one script: only then does a second spelling mean a release
        // for another audience.
        if (songHangul == songLatin) return false
        val hangul = hangulRun.findAll(title).joinToString("") { it.value }
        val latin = latinRun.findAll(title).joinToString(" ") { it.value }
        if (hangul.isEmpty() || latin.isEmpty()) return false
        val a = romanize(hangul).replace(nonAlnumAscii, "")
        val b = latin.lowercase().replace(nonAlnumAscii, "")
        if (a.isEmpty() || b.isEmpty()) return false
        return a == b || a.contains(b) || b.contains(a)
    }

    /**
     * The same list without another-language duplicates.
     *
     * A search answers a Korean song with the Korean release and its Japanese version a
     * few rows apart. The original is what the listener means by the title, so the
     * translation is shown only when nothing in the list is the original (v2.8.0).
     */
    fun preferOriginal(rows: List<Track>): List<Track> {
        if (rows.size < 2) return rows
        fun key(title: String): String = title.lowercase()
            .replace(remarksKey, " ")
            .replace(nameClean, "")
        // One key per *song*, not per title (v2.14.4). The set used to be the title alone,
        // so every row named "Rebels" - Tom Petty's, and the fifty others the store answers
        // with - collapsed to one, and a search for "rebels" showed "곡 2개": the store's
        // rows, the YouTube Music catalogue's rows and this listener's REBELS all shared one
        // key. Two different artists' songs that share a name are two songs.
        fun songKey(row: Track): String = key(row.title) + "|" + com.velomusic.app.data.SongIdentity.artistKey(row.artist)
        val originals = rows.filterNot { isLocalized(if (it.title.isNotBlank()) it.title else "", "") }
            .mapTo(HashSet()) { key(it.title) }
        val out = ArrayList<Track>(rows.size)
        val seen = HashSet<String>()
        rows.forEach { row ->
            val k = key(row.title)
            val localized = isLocalized(row.title)
            if (localized && k in originals) return@forEach
            if (!localized && !seen.add(songKey(row))) return@forEach
            out.add(row)
        }
        return out
    }

    /** True when this channel is the artist's own: "IU", "BTS", "아야츠노 유니 AYATSUNO YUNI". */    private fun channelIsArtist(channel: String, artist: String): Boolean {
        fun norm(value: String): String = value.lowercase()
            .replace(nameRemarks, " ")
            .replace(topicTail, " ")
            .replace(nameClean, "")
        val c = norm(channel).removeSuffix("official").removeSuffix("topic")
        val a = norm(artist)
        if (c.length < 2 || a.length < 2) return false
        if (c.contains(a) || a.contains(c)) return true
        // The same artist under the other script: the Korean store taught "COCO" as
        // "코코", so a Korean channel and a Latin name meet here - and the other way
        // round (v2.4.0).
        val korean = norm(com.velomusic.app.net.ITunes.koreanArtist(artist))
        if (korean.length >= 2 && (c.contains(korean) || korean.contains(c))) return true
        val latin = norm(com.velomusic.app.net.ITunes.latinArtist(artist))
        if (latin.length >= 2 && (c.contains(latin) || latin.contains(c))) return true
        return false
    }

    /**
     * The upload is the official recording of the song: a YouTube Music catalogue row (no
     * channel), an artist's `- Topic` channel, the label's own official audio or music video,
     * a distributor's upload, or the artist's own channel.
     *
     * A stage, a broadcast cut, a fancam, a cover, a remix, a backing track and a reaction
     * are always false. A row nobody can vouch for is false too: the app would rather leave
     * a song unmatched than play a performance of it.
     *
     * [channel] is the uploader when the source knows it (YouTube's own search) and blank
     * when the row came from the YouTube Music catalogue, whose ids are released songs.
     * [artist] is who the song is by, so the artist's own channel can be recognised.
     */
    fun isOfficialMusic(
        title: String,
        channel: String,
        artist: String = "",
        songTitle: String = ""
    ): Boolean {
        val key = memoKey(title, channel, artist, songTitle)
        return memoized(officialMusicMemo, key) {
            officialMusicUncached(title, channel, artist, songTitle)
        }
    }

    private fun officialMusicUncached(
        title: String,
        channel: String,
        artist: String,
        songTitle: String
    ): Boolean {
        // A Topic channel is the label's audio whatever the title says ("Live Forever").
        if (isTopicChannel(channel)) return true
        if (isStage(title, channel, songTitle)) return false
        if (isInstrumental(title, channel, songTitle)) return false
        if (isRework(title, channel, songTitle)) return false
        if (isNonMusic(title, songTitle)) return false
        // No channel: a YouTube Music catalogue row, which only ever holds released songs.
        if (channel.isBlank()) return true
        val t = title.lowercase()
        if (officialTitleWords.any { hasWord(t, it) }) return true
        val c = channel.lowercase().replace(" ", "")
        if (c.contains("vevo")) return true
        if (officialChannels.any { c.contains(it.replace(" ", "")) }) return true
        return channelIsArtist(channel, artist)
    }

    /**
     * The gate a *search result* passes: this upload is a song, as opposed to a performance,
     * a backing track, a rework or a clip about one (v2.14.0).
     *
     * It is deliberately softer than [isOfficialMusic], which decides which upload a tap
     * plays. A search is where a song is *found*, and the listener's report is that ordinary
     * songs did not appear at all ("안뜨는 노래가 너무 많아, eldon의 monster 나 rebels나") - because the
     * positive test wants a channel that vouches for the upload, while a row of the YouTube
     * Music `SONGS` tab has no channel, an artist's own channel spells the name only as the
     * channel, and a label's upload often says nothing about either. Here only what a song
     * is *not* is refused; the positive test still ranks what is left ([score]).
     */
    fun isSearchableSong(title: String, channel: String = "", songTitle: String = ""): Boolean {
        // v1.1.8: a lyric/audio upload is a song result even when its title names a show
        // ("[고등래퍼 3]ㅣLyrics/가사"): the listener asked for exactly that upload.
        if (isLyricAudioVideo(title, channel, songTitle)) return true
        if (isStage(title, channel, songTitle)) return false
        if (isInstrumental(title, channel, songTitle)) return false
        if (isRework(title, channel, songTitle)) return false
        if (isNonMusic(title, songTitle)) return false
        return true
    }

    /** The same gate for a row that carries its uploader in [Track.sourceChannel]. */
    fun isSearchableRow(track: Track, songTitle: String = ""): Boolean =
        isSearchableSong(track.title, track.sourceChannel ?: track.artist, songTitle)

    /**
     * The recording itself, for a row that carries its uploader in [Track.sourceChannel].
     *
     * v1.1.4: the artist passed to the gate is empty (unknown). A general YouTube row has
     * its uploader in both [Track.sourceChannel] and [Track.artist] (`streamItemToTrack`),
     * and handing that uploader to the gate as "the song's artist" made [channelIsArtist]
     * compare the channel with itself — true for every upload on YouTube. The gate now only
     * accepts a Topic channel, a label/distributor, VEVO or an upload whose own title says
     * it is the audio; the song's own artist gate (v2.15.7 [contradictedBy]) is untouched.
     */
    fun isOfficialRecording(track: Track, songTitle: String = ""): Boolean {
        val channel = track.sourceChannel?.takeIf { it.isNotBlank() }
            ?: track.artist.takeIf { isTopicChannel(it) }.orEmpty()
        return isOfficialMusic(track.title, channel, "", songTitle)
    }

    // ------------------------------------------------------------------
    // v1.1.8: the listener's order - official audio > lyric/audio uploads > nothing else
    // ------------------------------------------------------------------

    /**
     * Words that name a lyric upload: the song with its words on screen ("[가사/Lyrics]",
     * "Color Coded Lyrics", "Lyrics/가사", "번역"). The listener's second rank, actively
     * allowed and always ahead of a music video or a live stage.
     */
    val lyricVideoWords = listOf(
        "lyrics", "lyric", "가사", "color coded", "han/rom/eng", "han rom eng", "번역", "자막", "lrc"
    )

    /** Words that name an upload of the audio alone ("(Audio)", "[MP3 Audio]"). */
    val audioVideoWords = listOf("audio", "audio only", "mp3 audio", "mp3")

    /**
     * Words that disqualify an upload from the lyric rank and the audio rank even when its
     * title says "Lyrics"/"가사": a live stage, a broadcast, a fancam, a cover, a backing
     * track, a rework or a music video. Kept apart from [stageWords] because a show name in
     * a lyric upload's title ("[고등래퍼 3]ㅣLyrics/가사", "[쇼미더머니 11]ㅣLyrics/가사") does
     * not make it a stage - the listener asked for exactly that upload.
     */
    val lyricBlockWords = listOf(
        // Korean
        "라이브", "무대", "스테이지", "직캠", "콘서트", "페스티벌", "음악방송", "엠카운트다운",
        "뮤직뱅크", "인기가요", "음악중심", "열린음악회", "불후의 명곡",
        "교차편집", "무대영상", "라이브클립", "본방", "컴백무대", "데뷔무대",
        "풀캠", "안무", "댄스커버", "커버", "노래방", "반주", "리믹스", "열창", "현장", "생방송",
        "릴레이댄스", "잇츠라이브", "퍼포먼스", "쇼케이스", "버스킹", "원곡",
        // v1.1.9: live / variety shows are a performance even when the upload says 가사/Lyrics.
        "리무진서비스", "킬링보이스", "딩고", "더 시즌즈", "유희열", "온스테이지",
        "쇼케이스", "앵콜", "떼창", "방송", "엠카", "복면가왕", "비긴어게인",
        "노래자랑", "가요대전", "가요대축제", "멜론뮤직어워드", "골든디스크", "엠카운트다운",
        // English
        "live", "live stage", "live clip", "live performance", "stage", "stages", "fancam",
        "fan cam", "full cam", "concert", "in concert", "performance", "m countdown",
        "music bank", "inkigayo", "music core", "show music core", "studio choom",
        "killing voice", "killing verse", "it's live", "its live", "sketchbook", "festival",
        "tour", "world tour", "rehearsal", "soundcheck", "comeback stage", "special stage",
        "stage mix", "dance practice", "dance video", "dance performance", "dance cover",
        "dance ver", "dance version", "dance guide", "choreography", "choreography video",
        "band live", "acoustic live", "encore", "on stage", "mr removed", "tiny desk",
        "the seasons", "cover", "karaoke", "instrumental",
        // v1.1.9: the English names of the variety / live shows.
        "killing voice", "dingo", "onstage", "the first take", "first take", "npr music",
        "showcase", "begin again", "mma", "mama",
        "inst", "inst.", "remix", "slowed", "sped up", "speed up", "nightcore", "8d",
        "bass boosted", "1 hour", "1hour", "loop", "reaction", "teaser", "unboxing",
        "m/v", "mv", "music video", "official video", "official mv", "official m/v",
        "뮤직비디오", "mirrored"
    )

    /** A normal studio recording's length: a clip or an hour loop is not one. */
    const val LYRIC_MIN_SEC = 60L
    const val LYRIC_MAX_SEC = 600L

    /** How close the upload's length has to be to the song's own when that is known. */
    const val LYRIC_DURATION_TOLERANCE_SEC = 15L
    const val LYRIC_DURATION_MAX_TOLERANCE_SEC = 20L

    private fun isLyricOrAudioUpload(
        title: String,
        channel: String,
        songTitle: String,
        durationSec: Long,
        targetDurationSec: Long,
        markers: List<String>
    ): Boolean {
        if (title.isBlank()) return false
        val t = title.lowercase()
        val own = songTitle.lowercase()
        if (isStageChannel(channel)) return false
        if (isMusicVideo(title, songTitle)) return false
        if (isInstrumental(title, channel, songTitle)) return false
        if (isRework(title, channel, songTitle)) return false
        if (isNonMusic(title, songTitle)) return false
        if (lyricBlockWords.any { countWord(t, it) > countWord(own, it) }) return false
        if (!markers.any { countWord(t, it) > countWord(own, it) }) return false
        if (durationSec > 0L && (durationSec < LYRIC_MIN_SEC || durationSec > LYRIC_MAX_SEC)) return false
        if (targetDurationSec > 0L && durationSec > 0L &&
            kotlin.math.abs(targetDurationSec - durationSec) > LYRIC_DURATION_MAX_TOLERANCE_SEC
        ) return false
        return true
    }

    /**
     * v1.1.8: a lyric upload - the song with its lyrics on screen ("[가사/Lyrics]",
     * "Color Coded Lyrics", "Lyrics/가사"). Never a stage, a fancam, a cover, a backing
     * track, a music video, a clip or a loop - and, when the song's own length is known,
     * the upload has to be that recording (+-15s, at most +-20s; seconds [LYRIC_DURATION_MAX_TOLERANCE_SEC]).
     */
    fun isLyricVideo(
        title: String,
        channel: String = "",
        songTitle: String = "",
        durationSec: Long = 0L,
        targetDurationSec: Long = 0L
    ): Boolean = isLyricOrAudioUpload(title, channel, songTitle, durationSec, targetDurationSec, lyricVideoWords)

    /**
     * v1.1.8: an upload of the audio alone ("(Audio)", "[MP3 Audio]"), without lyrics on
     * screen. The "Official Audio" title is handled by [officialAudioTitle] / [ownedAudio].
     */
    fun isAudioVideo(
        title: String,
        channel: String = "",
        songTitle: String = "",
        durationSec: Long = 0L,
        targetDurationSec: Long = 0L
    ): Boolean {
        if (officialAudioTitle(title)) return false
        return isLyricOrAudioUpload(title, channel, songTitle, durationSec, targetDurationSec, audioVideoWords)
    }

    /** v1.1.8: a lyric upload or an audio-only upload (the listener's second rank). */
    fun isLyricAudioVideo(
        title: String,
        channel: String = "",
        songTitle: String = "",
        durationSec: Long = 0L,
        targetDurationSec: Long = 0L
    ): Boolean = isLyricVideo(title, channel, songTitle, durationSec, targetDurationSec) ||
        isAudioVideo(title, channel, songTitle, durationSec, targetDurationSec)

    /** True when the title claims the official audio ("Official Audio", "Audio Only", "Official Music"). */
    fun officialAudioTitle(title: String): Boolean {
        val t = title.lowercase()
        return hasWord(t, "official audio") || hasWord(t, "audio only") || hasWord(t, "official music")
    }

    /**
     * v1.1.8: does the upload's title name the song's artist?
     *
     * A fan's lyric/audio upload carries the artist in its title ("Zion.T(자이언티) - 눈
     * (Feat. 이문세) [가사/Lyrics]") while its channel is the fan's own name (웅키). The
     * gate checks the title there instead of the channel, so a same-named song by another
     * artist is still refused.
     */
    fun titleNamesArtist(artist: String, title: String): Boolean {
        val parts = creditParts(artist)
        if (parts.isEmpty() || title.isBlank()) return false
        val raw = title.lowercase()
        val shaped = titleShape(title)
        val direct = parts.any { part ->
            val p = part.lowercase().trim()
            if (p.length >= 2 && raw.contains(p)) return@any true
            val shape = titleShape(part)
            shape.length >= 3 && shaped.contains(shape)
        }
        if (direct) return true
        // v1.1.10 한글↔영문 아티스트: "시스템 서울 - WISH YOU" is a title of "system seoul".
        return com.velomusic.app.data.ArtistAliases.forms(artist).any { form ->
            val p = form.lowercase().trim()
            if (p.length >= 2 && raw.contains(p)) return@any true
            val shape = titleShape(form)
            shape.length >= 3 && shaped.contains(shape)
        }
    }

    /**
     * Words that say the upload itself is a low-quality file (v1.1.10): the listener's
     * report was that official music on YouTube is sometimes poor quality — "what is love가
     * 대표적" — so a re-encoded low bitrate upload is never chosen while any real recording or
     * lyric video exists.
     */
    val lowQualityWords = listOf(
        "저음질", "저용량", "음질 안좋", "음질 구림", "low quality", "low-quality", "low bitrate",
        "low-bitrate", "128kbps", "64kbps", "96kbps", "용량 줄인", "압축 음원"
    )

    fun isLowQualityUpload(title: String): Boolean {
        val t = title.lowercase()
        return lowQualityWords.any { t.contains(it) }
    }

    /**
     * v1.1.8 - the listener's order for the upload a tap plays:
     *
     *  0 the official pure audio itself: Art Track (ATV), `- Topic`, the artist's or the
     *    label's "Official Audio", a YouTube Music catalogue row;
     *  1 a lyric video ("[가사/Lyrics]", "Color Coded Lyrics", "Lyrics/가사");
     *  2 an audio-only upload ("(Audio)", "[MP3 Audio]");
     *  3 another official upload - the label's or the artist's music video or video;
     *  4 everything else (a stage, a fancam, a cover, a backing track, a re-upload).
     *
     * A music video is never ahead of a lyric or audio upload, even on the label's own
     * channel; a live stage or a cover is never chosen while any of the above exists.
     */
    fun playbackTier(
        track: Track,
        channel: String,
        artist: String = "",
        songTitle: String = "",
        targetDurationSec: Long = 0L
    ): Int {
        if (isArtTrackRow(track)) return 0
        if (isTopicChannel(channel)) return 0
        if (channel.isBlank() && track.kind == TrackKind.MUSIC) return 0
        // v1.1.10: a low-quality re-upload is never a recording to pick.
        if (isLowQualityUpload(track.title)) return 4
        if (ownedAudio(track.title, channel, artist)) return 0
        if (officialAudioTitle(track.title) &&
            (artist.isBlank() || isLabelChannel(channel) || titleNamesArtist(artist, track.title))
        ) return 0
        if (isLyricVideo(track.title, channel, songTitle, track.durationSec, targetDurationSec)) return 1
        // An audio-only upload is trusted only from the artist's or the label's own channel:
        // any re-upload can put "(Audio)"/"[MP3 Audio]" on its title (TWICE [MP3 Audio] on a
        // fan channel). It is never an official row on the strength of the word "audio".
        if (isAudioVideo(track.title, channel, songTitle, track.durationSec, targetDurationSec)) {
            return if (channelIsArtist(channel, artist) || isLabelChannel(channel)) 2 else 4
        }
        if (isStage(track.title, channel, songTitle)) return 4
        if (isInstrumental(track.title, channel, songTitle)) return 4
        if (isRework(track.title, channel, songTitle)) return 4
        if (isNonMusic(track.title, songTitle)) return 4
        if (isOfficialMusic(track.title, channel, artist, songTitle)) return 3
        return 4
    }

    /** The strictest answer: the label's audio itself, not a music video. */
    fun isOfficialAudio(title: String, channel: String, songTitle: String = ""): Boolean {
        if (isTopicChannel(channel)) return true
        if (isStage(title, channel, songTitle)) return false
        if (isInstrumental(title, channel, songTitle)) return false
        if (isRework(title, channel, songTitle)) return false
        if (isNonMusic(title, songTitle)) return false
        val t = title.lowercase()
        return hasWord(t, "official audio") || hasWord(t, "audio only") ||
            hasWord(t, "topic") || hasWord(t, "audio")
    }

    /**
     * What this upload's title and channel are worth on top of a title match: a large
     * penalty for a stage or a rework, a bonus for the channels that carry the official
     * audio. Anything that is not the recording is pushed below every official row.
     */
    fun score(
        title: String,
        channel: String = "",
        songTitle: String = "",
        artist: String = "",
        durationSec: Long = 0L,
        targetDurationSec: Long = 0L
    ): Int {
        // v1.1.8: the lyric/audio uploads are judged first - a lyric video whose title
        // names a show ("[고등래퍼 3]ㅣLyrics/가사") is the listener's second rank, not a stage.
        val lyric = isLyricAudioVideo(title, channel, songTitle, durationSec, targetDurationSec)
        if (!lyric) {
            if (isStage(title, channel, songTitle)) return -90
            if (isInstrumental(title, channel, songTitle)) return -95
        }
        val t = title.lowercase()
        val c = channel.lowercase()
        var score = 0
        if (c.endsWith("- topic")) score += 18
        if (audioWords.any { hasWord(t, it) }) score += 10
        if (c.contains("vevo")) score += 6
        // A remix or an acoustic version is the right song with the wrong arrangement:
        // playable, but never ahead of the recording the catalogue row describes.
        if (isRework(title, channel, songTitle)) score -= 22
        // Nothing the app can vouch for is a candidate: a re-upload, a video about the song.
        // This is the penalty that used to be a small one, which let a live stage win
        // whenever the official audio was absent (v2.0.2).
        val official = isOfficialMusic(title, channel, artist, songTitle)
        // v1.1.10: an upload of a version-titled song (Remix/Live/…) is not penalised for
        // being on a re-upload channel when it names the song and the artist.
        val allowedVersion = isVersionTitled(songTitle) && titleNamesArtist(artist, title) &&
            !isStage(title, channel, songTitle) && !isInstrumental(title, channel, songTitle) &&
            !isRework(title, channel, songTitle)
        if (!official && !lyric) score -= if (allowedVersion) 0 else 70
        // v1.1.8: the listener ranks a lyric/audio upload above a music video - it is
        // actively allowed (second rank), not a shady upload.
        if (lyric && !official) score += 2
        // v1.1.10: a "저음질/low quality" re-upload is below everything else.
        if (isLowQualityUpload(title)) score -= 60
        // v1.1.8: a music video is the video of the song, never ahead of the audio or a
        // lyric/audio upload - even on the label's or the artist's own channel.
        if (isMusicVideo(title, songTitle)) {
            val vouched = c.replace(" ", "").contains("vevo") ||
                isLabelChannel(channel) || channelIsArtist(channel, artist)
            if (vouched) score -= 6 else score -= 12
        }
        return score
    }

    // ------------------------------------------------------------------
    // Whose song it is
    // ------------------------------------------------------------------

    /**
     * The artist name an upload belongs to, as far as its own row says.
     *
     * An artist's `- Topic` channel carries the store's own spelling of the name, and a
     * YouTube Music row carries the artist line. A label's channel (1theK, Stone Music) does
     * not say who sings, so nothing is claimed for it - the empty answer is what keeps the
     * gate below from refusing a real upload.
     */
    fun uploaderArtist(track: Track): String {
        val channel = track.sourceChannel.orEmpty().ifBlank { track.artist }
        val topic = channel.replace(topicTailAny, "").trim()
        if (isTopicChannel(channel)) return topic
        // A YouTube Music row has no channel of its own: its artist line is the artist.
        if (track.sourceChannel.isNullOrBlank()) return track.artist.trim()
        // v2.15.7: the channel's own name is who uploaded this. It used to answer "" for
        // every channel that is not a Topic one, which silently switched the artist gate off
        // for every general-YouTube row: G-DRAGON's own channel "OfficialGDRAGON" uploading
        // "HOME SWEET HOME (Official Audio)" was never asked whose song it is, and only a
        // 60-second length difference could stop it. A distributor's channel (1theK, Stone
        // Music…) names no singer and is exempted by [contradictedBy] instead.
        return channel.trim()
    }

    /** Letters and digits only, lowercase - the shape two spellings of a name share. */
    private fun nameShape(value: String): String = value.lowercase()        .replace(nameRemarks, " ")
        .replace(topicTail, " ")
        .replace(officialTail, " ")
        .replace(nameClean, "")

    /** Names that say "the player did not tell us": none of them can contradict anybody. */
    private val unknownNames = setOf(
        "youtubemusic", "youtube", "topic", "unknown", "variousartists", "album", "single"
    )

    private fun onlyLatin(value: String): Boolean =
        value.isNotBlank() && value.none { it in '\uAC00'..'\uD7A3' || it in '\u3131'..'\u318E' || it in '\u3040'..'\u30FF' || it in '\u4E00'..'\u9FFF' }

    /**
     * True when two spellings name the same artist.
     *
     * The store spells one artist several ways ("ILLIT", "아일릿", "eldon", "Eldon"), so the
     * names are compared as letters and digits, both ways round, then through the names the
     * app has already learned for the other script. A blank side names nobody and agrees
     * with everyone.
     */
    fun sameArtist(one: String, other: String): Boolean =
        sameArtistKnown(one, other) || sameArtistCredit(one, other)

    /** The comparisons [sameArtist] has always made: the shapes as they stand, then learned names. */
    private fun sameArtistKnown(one: String, other: String): Boolean {
        // v1.1.10 한글↔영문 아티스트 표: 시스템 서울 / System Seoul, 뉴진스 / NewJeans …
        if (com.velomusic.app.data.ArtistAliases.same(one, other)) return true
        val a = nameShape(one)
        val b = nameShape(other)
        if (a.length < 2 || b.length < 2) return true
        if (a == b || a.contains(b) || b.contains(a)) return true
        // The known Korean spelling of one side is the other side (v2.15.7): the table and the
        // pairs the store taught map "BTS" to "방탄소년단", and that was read as "learned
        // nothing" because the answer was the other name itself - so a song's Korean artist
        // and the Latin channel of the same act contradicted each other.
        val koreanOfOne = runCatching { ITunes.koreanArtist(one) }.getOrNull()
        val koreanOfOther = runCatching { ITunes.koreanArtist(other) }.getOrNull()
        if (koreanOfOne != null && nameShape(koreanOfOne) == b) return true
        if (koreanOfOther != null && nameShape(koreanOfOther) == a) return true
        // The other script, as the store already taught it.
        val options = listOfNotNull(
            runCatching { ITunes.koreanArtist(one) }.getOrNull(),
            runCatching { ITunes.latinArtist(one) }.getOrNull(),
            runCatching { ITunes.koreanArtist(other) }.getOrNull(),
            runCatching { ITunes.latinArtist(other) }.getOrNull()
        )
        return options.any { candidate ->
            val c = nameShape(candidate)
            // A look-up that learned nothing answers with the name it was asked about; that
            // is not evidence of a shared artist (v2.10.0).
            c.length >= 2 && c != a && c != b &&
                (c.contains(a) || c.contains(b) || a.contains(c) || b.contains(c))
        }
    }

    // ------------------------------------------------------------------
    // The same act, spelled with a legal name and a stage name (v2.15.4)
    // ------------------------------------------------------------------

    /**
     * The individual names inside an artist credit.
     *
     * A store credit is written as the label wrote it - "릴타치 & 호치키스" - while a YouTube
     * Music catalogue row may carry the legal names with the stage names in brackets:
     * "강현준(Lil tachi), 김호진(HOTCHKISS)". Splitting the credit on its separators and
     * opening its brackets gives the names that can be compared one by one.
     */
    private val creditSplit = Regex(
        "\\s*(?:&|,|/|\\+|·|\\band\\b|\\bwith\\b|\\bfeat\\.?|\\bft\\.?)\\s*",
        RegexOption.IGNORE_CASE
    )

    fun creditParts(artist: String): List<String> {
        val cleaned = artist.trim()
        val out = LinkedHashSet<String>()
        if (cleaned.isEmpty()) return emptyList()
        fun add(value: String) {
            val v = value.trim()
            if (v.length >= 2) out.add(v)
        }
        val pieces = cleaned.split(creditSplit).map { it.trim() }.filter { it.isNotEmpty() }
        if (pieces.size <= 1) {
            add(cleaned)
        } else {
            pieces.forEach { add(it) }
        }
        // "강현준(Lil tachi)" offers both 강현준 and Lil tachi.
        pieces.forEach { piece ->
            val open = piece.indexOfAny(charArrayOf('(', '（', '[', '【'))
            if (open > 0) add(piece.substring(0, open))
            var index = 0
            while (index < piece.length) {
                val o = piece[index]
                val close = when (o) { '(' -> ')'; '（' -> '）'; '[' -> ']'; '【' -> '】'; else -> null }
                if (close != null) {
                    val end = piece.indexOf(close, index + 1)
                    if (end > index + 1) {
                        add(piece.substring(index + 1, end))
                        index = end + 1
                        continue
                    }
                }
                index++
            }
        }
        return out.toList()
    }

    /** A name as it sounds, letters only: Hangul read as Latin ("릴타치" → "riltachi"). */
    private fun soundOf(value: String): String = titleShape(nameShape(value))

    /** Levenshtein distance, for two short names. */
    private fun distance(a: String, b: String): Int {
        var previous = IntArray(b.length + 1) { it }
        var current = IntArray(b.length + 1)
        for (i in 1..a.length) {
            current[0] = i
            for (j in 1..b.length) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                current[j] = minOf(current[j - 1] + 1, previous[j] + 1, previous[j - 1] + cost)
            }
            val swap = previous; previous = current; current = swap
        }
        return previous[b.length]
    }

    /**
     * True when two spellings of a name sound like one another.
     *
     * "Lil tachi" is how "릴타치" is written in Latin letters, and "릴타치" is how HOTCHKISS is
     * written in Hangul; read as letters ("riltachi", "liltachi") they differ by one letter,
     * while "빌런의 앨범" ("bilreono...") and "G-DRAGON" ("gdragon") share nothing. At most two
     * fifths of the letters may differ.
     */
    fun soundsAlike(one: String, other: String): Boolean {
        val x = soundOf(one)
        val y = soundOf(other)
        if (x.length < 2 || y.length < 2) return false
        if (x == y || x.contains(y) || y.contains(x)) return true
        val longest = maxOf(x.length, y.length)
        return distance(x, y) * 10 <= longest * 4
    }

    /**
     * True when every name of [one]'s credit matches a name of [other]'s credit by sound.
     *
     * This is what lets a store credit "릴타치 & 호치키스" meet the catalogue's
     * "강현준(Lil tachi), 김호진(HOTCHKISS)": 릴타치 ~ Lil tachi (8 of 8 letters but one) and
     * 호치키스 ~ HOTCHKISS (six of ten). A name that mixes Hangul and Latin is a credited line,
     * not a different act.
     */
    fun sameArtistCredit(one: String, other: String): Boolean {
        val mine = creditParts(one)
        val theirs = creditParts(other)
        if (mine.isEmpty() || theirs.isEmpty()) return false
        return mine.all { a -> theirs.any { b -> soundsAlike(a, b) } }
    }

    // ------------------------------------------------------------------
    // The title as it is written, not as a fragment of another word (v2.15.4)
    // ------------------------------------------------------------------

    enum class TitleRelation { NONE, WHOLE, PREFIX, CONTAINS }

    private val sequelToken = Regex("^(\\d+|i{1,3}|iv|v|vi{0,3}|ix|pt\\.?\\d+|part\\.?\\d+)$", RegexOption.IGNORE_CASE)

    /**
     * How [candTitle] states [songTitle], both already run through
     * [com.velomusic.app.net.ITunes.normalize].
     *
     * The shapes are compared at word boundaries: "눈" is a word of "눈 (Prod. by 기리보이)" and
     * starts it, so that is the song; but the letters "nun" also sit inside "cheosnuni" ("첫눈이
     * 와 First Snow"), which is another song's title, so a fragment inside a word is not a
     * match. A title followed by a number ("눈 2") is a sequel with its own name.
     */
    fun titleRelation(songTitle: String, candTitle: String): TitleRelation {
        val songShape = titleShape(songTitle)
        val candShape = titleShape(candTitle)
        if (songShape.isEmpty() || candShape.isEmpty()) return TitleRelation.NONE
        if (songShape == candShape) return TitleRelation.WHOLE
        val tokens = candTitle.split(' ').map { it.trim() }.filter { it.isNotEmpty() }
            .map { titleShape(it) }.filter { it.isNotEmpty() }
        if (tokens.isEmpty()) return TitleRelation.NONE
        // A prefix of whole words: "눈 (Prod. by 기리보이)" = 눈 + the producer credit.
        var acc = StringBuilder()
        for (i in tokens.indices) {
            acc.append(tokens[i])
            if (acc.toString() == songShape) {
                if (i == tokens.size - 1) return TitleRelation.WHOLE
                // "눈 2", "눈 Pt.2": the sequel's own name, not this song with a credit.
                if (sequelToken.matches(tokens[i + 1])) return TitleRelation.NONE
                return TitleRelation.PREFIX
            }
            if (acc.length > songShape.length) break
        }
        // Any run of whole words inside a longer title: "하루하루 Haru Haru" is 하루하루 still.
        for (start in tokens.indices) {
            acc = StringBuilder()
            for (end in start until tokens.size) {
                acc.append(tokens[end])
                if (acc.toString() == songShape) return TitleRelation.CONTAINS
                if (acc.length > songShape.length) break
            }
        }
        return TitleRelation.NONE
    }

    /**
     * True when an upload clearly belongs to a different artist than the song's.
     *
     * A title match alone is not the song. Searching "monster" answered with a pop hit of
     * the same name, and its official audio - vouched for by its own Topic channel - played
     * instead of eldon's "Monster": the title was exact, so the ranking was happy and only
     * the artist was wrong (the listener's report, v2.10.0).
     *
     * Another script is a translation only when the two names sound like one person:
     * "아야츠노 유니" and "Ayatsuno Yuni" do ([sameArtist]), and that is answered before this
     * point. A name that sounds nothing like the song's - "빌런의 앨범" against "G-DRAGON",
     * whose hugely popular "HOME SWEET HOME" shares the exact title - is another artist, and
     * its upload cannot be this song (v2.15.4). A length that is minutes apart is a second
     * witness, when both are known.
     */
    fun contradicts(
        songArtist: String,
        candidateArtist: String,
        songDurationSec: Long = 0L,
        candidateDurationSec: Long = 0L
    ): Boolean {
        if (songArtist.isBlank() || candidateArtist.isBlank()) {
            // The name agrees, but two lengths far apart can still say it is another take.
            return farApart(songDurationSec, candidateDurationSec)
        }
        // A shelf or a placeholder is not somebody who can contradict anybody.
        if (nameShape(songArtist) in unknownNames || nameShape(candidateArtist) in unknownNames) {
            return false
        }
        // v2.15.7: a length minutes apart is another take, whether the two names agree or
        // not. The same artist's own 520-second film of a 200-second song is not the song
        // (Loop), and a non-Latin name in the same script whose length disagrees is not
        // either ("빌런의 앨범" 178s against "艾志恒Asen" 265s).
        if (farApart(songDurationSec, candidateDurationSec)) return true
        if (sameArtist(songArtist, candidateArtist)) return false
        // "Various Artists" is a shelf, not somebody: it contradicts nobody.
        if (nameShape(songArtist) == "variousartists" || nameShape(candidateArtist) == "variousartists") {
            return false
        }
        // Another script that is not a known or a similar-sounding name for this artist.
        if (onlyLatin(songArtist) != onlyLatin(candidateArtist)) return true
        // Two different names in the same script that share no word: another artist.
        return !sharesWord(songArtist, candidateArtist)
    }

    /**
     * Another artist's upload of the same title, for a row of [song].
     *
     * The uploader of a general-YouTube row is its channel ([uploaderArtist]); a channel
     * that is a label or a distributor (1theK, Stone Music, SMTOWN…) does not say who
     * sings, so only a length minutes apart can contradict it. Every other channel is the
     * uploader's own name and is compared with the song's artist (v2.15.7).
     */
    fun contradictedBy(song: Track, candidate: Track): Boolean {
        val channel = candidate.sourceChannel.orEmpty().trim()
        // v1.1.10: a version-titled song ("Luo Lei (Douyin Remix)") is carried on YouTube
        // mostly by re-uploads; an upload that states the song and the artist is that
        // recording, whatever channel posted it. The length is still the witness.
        if (allowsVersionUpload(song, candidate)) return farApart(song.durationSec, candidate.durationSec)
        if (channel.isNotEmpty() && !isTopicChannel(channel) && isLabelChannel(channel)) {
            return farApart(song.durationSec, candidate.durationSec)
        }
        // v1.1.8: a fan's lyric/audio upload names the artist in its title, not its channel
        // ("Zion.T(자이언티) - 눈 (Feat. 이문세) [가사/Lyrics]" on 웅키). Judge it by the title:
        // the artist has to be named there, and the length has to be the song's own.
        if (isLyricAudioVideo(candidate.title, channel, song.title, candidate.durationSec, song.durationSec)) {
            if (farApart(song.durationSec, candidate.durationSec)) return true
            return !titleNamesArtist(song.artist, candidate.title)
        }
        // v1.1.8: an "Official Audio" upload that names the artist in its title (a small label's
        // own channel, "Leellamarz - 거리에서 [Official Audio]"): the claim and the name are
        // the evidence, the length is the witness. Another artist's same-named claiming upload
        // (G-DRAGON's "HOME SWEET HOME (Official Audio)" for 빌런의 앨범) still contradicts.
        if (officialAudioTitle(candidate.title) && titleNamesArtist(song.artist, candidate.title)) {
            return farApart(song.durationSec, candidate.durationSec)
        }
        val who = uploaderArtist(candidate)
        if (who.isBlank()) {
            return farApart(song.durationSec, candidate.durationSec)
        }
        return contradicts(song.artist, who, song.durationSec, candidate.durationSec)
    }

    private fun farApart(a: Long, b: Long): Boolean =
        a > 0L && b > 0L && kotlin.math.abs(a - b) > 60L

    private fun sharesWord(a: String, b: String): Boolean {
        val words = wordTokens
        val left = words.findAll(a.lowercase()).map { it.value }.toSet()
        val right = words.findAll(b.lowercase()).map { it.value }.toSet()
        return left.any { it in right }
    }

    /** Convenience for a candidate row of [song]. */
    fun trackScore(track: Track, song: Track? = null): Int =
        score(
            track.title,
            track.sourceChannel ?: track.artist,
            song?.title.orEmpty(),
            song?.artist.orEmpty(),
            track.durationSec,
            song?.durationSec ?: 0L
        )

    /**
     * True when the row itself came from a broadcaster or a music show: a saved stage cut.
     *
     * Used where a list has no song to compare against (a library shelf, the day's mix), so
     * the channel is the only evidence there is. A song whose own name carries a stage word
     * ("Live Forever") is not thrown away by this: only the channel decides.
     */
    fun isBroadcastUpload(track: Track): Boolean =
        isStageChannel(track.sourceChannel ?: track.artist)

    /** Rows that are a performance, a cover or a backing track, dropped from a list. */
    fun withoutStages(rows: List<Track>, songTitle: String = ""): List<Track> =
        rows.filter { !isStage(it.title, it.sourceChannel ?: it.artist, songTitle) }
}
