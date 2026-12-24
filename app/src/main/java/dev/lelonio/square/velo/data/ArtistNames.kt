package dev.lelonio.square.velo.data

/**
 * One artist, one spelling.
 *
 * A Korean store row and a YouTube channel can name the same person differently - the
 * screenshot the listener sent had SUPADOPA twice, once by "아야츠노 유니" and once by
 * "Ayatsuno Yuni", as two different songs in 빠르게 선택 (v2.9.1). The store's own Korean
 * answer is learned at runtime ([dev.lelonio.square.velo.net.ITunes.artistAliases]) but only for a
 * row that went through that lookup; a row that came from YouTube never does, so it keeps
 * its Latin name and becomes a second artist.
 *
 * This is the part that does not need the network: the Latin spelling of artists the app is
 * already likely to meet is mapped to the Korean one, and every lookup that asks for "the
 * Korean name of this artist" falls back to it. A name the store taught always wins over
 * this table; a name that is not here is returned as it is.
 */
object ArtistNames {

    /**
     * Latin spelling (lowercase) to the Korean name it is known by here.
     *
     * Deliberately small and hand-checked: a wrong mapping would rename an artist for ever
     * in the library, so only names that are certain are listed.
     */
    private val toKorean: Map<String, String> = mapOf(
        // The listener's own shelf, and the vtubers it is built around.
        "ayatsuno yuni" to "아야츠노 유니",
        "ayatsuno-yuni" to "아야츠노 유니",
        "tenmiri" to "텐미리",
        "tenmiri ch" to "텐미리",
        // K-pop, spelled the two ways the two stores spell it.
        "illit" to "아일릿",
        "ive" to "아이브",
        "aespa" to "에스파",
        "newjeans" to "뉴진스",
        "le sserafim" to "르세라핌",
        "lesserafim" to "르세라핌",
        "(g)i-dle" to "(여자)아이들",
        "g-idle" to "(여자)아이들",
        "blackpink" to "블랙핑크",
        "twice" to "트와이스",
        "itzy" to "있지",
        "stray kids" to "스트레이 키즈",
        "bts" to "방탄소년단",
        "seventeen" to "세븐틴",
        "enhypen" to "엔하이픈",
        "tomorrow x together" to "투모로우바이투게더",
        "txt" to "투모로우바이투게더",
        "red velvet" to "레드벨벳",
        "taeyeon" to "태연",
        "iu" to "아이유",
        "nmixx" to "엔믹스",
        "babymonster" to "베이비몬스터",
        "kiss of life" to "키스오브라이프",
        "zerobaseone" to "제로베이스원",
        "boynextdoor" to "보이넥스트도어",
        "riize" to "라이즈",
        "tws" to "투어스",
        "day6" to "데이식스",
        "akmu" to "악뮤",
        "lim young woong" to "임영웅",
        "brave girls" to "브레이브걸스",
        "bravegirls" to "브레이브걸스",
        "a20 & a20 lite" to "A20 & A20 LITE"
    )

    /** The Korean name of [name] when this table knows it, otherwise [name]. */
    fun korean(name: String): String {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return trimmed
        return toKorean[trimmed.lowercase().replace(Regex("\\s+"), " ")] ?: trimmed
    }

    /** Whether [name] is the Latin spelling this table knows. */
    fun has(name: String): Boolean =
        toKorean.containsKey(name.trim().lowercase().replace(Regex("\\s+"), " "))

    /**
     * Whether the name is a YouTube channel's decoration rather than an artist.
     *
     * "Artist - Topic", "Artist Official", "Artist VEVO", "Artist Music" are channels that
     * carry an artist's uploads; the artist is the part before the decoration. A row whose
     * artist is only such a channel is not offered as an artist of its own.
     */
    fun channelDecoration(name: String): String? {
        val decorated = Regex(
            "\\s*[-–]?\\s*(topic|official|vevo|music|channel)\\s*$",
            RegexOption.IGNORE_CASE
        )
        val hit = decorated.find(name.trim()) ?: return null
        // "Official" is also part of real names ("Official髭男dism"); only a tail with a
        // separator, or one of the channel-only words, counts.
        val tail = hit.value.trim()
        val separated = tail.startsWith("-") || tail.startsWith("–")
        if (!separated && !listOf("topic", "vevo").contains(tail.lowercase())) return null
        return name.trim().substringBefore(hit.value).trim().ifBlank { null }
    }

    /** [name] without its channel decoration, when it carries one. */
    fun withoutChannel(name: String): String = channelDecoration(name) ?: name
}
