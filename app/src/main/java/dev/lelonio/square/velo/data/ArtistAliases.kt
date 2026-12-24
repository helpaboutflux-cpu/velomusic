package dev.lelonio.square.velo.data

import dev.lelonio.square.velo.net.OfficialAudio

/**
 * 한글 ↔ 영문 아티스트 검색 매칭 (v2.15.12).
 *
 * The listener's request: "영어로 된 아티스트를 한국어로 해도 나오게 해줘 예를 들면 시스템 서울
 * 같은". The US store lists `system seoul` and almost nothing for its Korean spelling, and a
 * Korean lyric channel names `시스템 서울` where the store names `System Seoul`. So two
 * things are kept here:
 *
 *  - a small hand-checked table of Korean spellings and the English name the catalogue
 *    uses (시스템 서울 → System Seoul, 뉴진스 → NewJeans, …), both directions;
 *  - a light romanisation fallback ([romeTerm]) for a Korean query that is not in the table.
 *
 * [searchTerms] gives the iTunes search the extra terms to ask in parallel, and [same] lets
 * the catalogue merge and the official-audio gate treat both spellings as one artist.
 * Everything is pure and tiny, so it costs nothing and is checked without a network.
 */
object ArtistAliases {

    /**
     * Korean spelling (normalised: lowercase, single spaces) -> the English name the
     * store/catalogue uses. Deliberately only names whose official spelling is certain.
     */
    private val koToLatin: Map<String, String> = linkedMapOf(
        // The listener's own example and its neighbours.
        "시스템 서울" to "System Seoul",
        "시스템서울" to "System Seoul",
        // K-pop, the spellings the two catalogues disagree on.
        "뉴진스" to "NewJeans",
        "르세라핌" to "LE SSERAFIM",
        "아일릿" to "ILLIT",
        "방탄소년단" to "BTS",
        "트와이스" to "TWICE",
        "블랙핑크" to "BLACKPINK",
        "데이식스" to "DAY6",
        "데이 식스" to "DAY6",
        "스트레이 키즈" to "Stray Kids",
        "스트레이키즈" to "Stray Kids",
        "세븐틴" to "SEVENTEEN",
        "에스파" to "aespa",
        "아이브" to "IVE",
        "아이유" to "IU",
        "태연" to "Taeyeon",
        "엔하이픈" to "ENHYPEN",
        "있지" to "ITZY",
        "레드벨벳" to "Red Velvet",
        "엔믹스" to "NMIXX",
        "베이비몬스터" to "BABYMONSTER",
        "키스오브라이프" to "KISS OF LIFE",
        "제로베이스원" to "ZEROBASEONE",
        "보이넥스트도어" to "BOYNEXTDOOR",
        "라이즈" to "RIIZE",
        "투어스" to "TWS",
        "투모로우바이투게더" to "TOMORROW X TOGETHER",
        "악뮤" to "AKMU",
        "임영웅" to "Lim Young Woong",
        "브레이브걸스" to "Brave Girls",
        "(여자)아이들" to "(G)I-DLE",
        "여자아이들" to "(G)I-DLE",
        "마마무" to "MAMAMOO",
        "여자친구" to "GFRIEND",
        "갓세븐" to "GOT7",
        "몬스타엑스" to "MONSTA X",
        "엑소" to "EXO",
        "샤이니" to "SHINee",
        "소녀시대" to "Girls' Generation",
        "슈퍼주니어" to "SUPER JUNIOR",
        "엔시티" to "NCT",
        "싸이" to "PSY",
        "지코" to "ZICO",
        "아이오아이" to "I.O.I",
        "워너원" to "Wanna One",
        "아야츠노 유니" to "Ayatsuno Yuni",
        "텐미리" to "Tenmiri"
    )

    /** English name (normalised) -> Korean spelling, built from the same table. */
    private val latinToKo: Map<String, String> = buildMap {
        for ((ko, latin) in koToLatin) {
            putIfAbsent(key(latin), ko)
        }
    }

    private fun key(name: String): String =
        name.trim().lowercase().replace(Regex("\\s+"), " ")

    private fun compact(name: String): String =
        OfficialAudio.romanize(name.lowercase())
            .filter { it.isLetterOrDigit() }
            .removeSuffix("topic")
            .removeSuffix("official")

    /** The English name the catalogue uses, when the table knows this Korean artist. */
    fun latin(korean: String): String? {
        val k = key(korean)
        if (k.isEmpty()) return null
        koToLatin[k]?.let { return it }
        return koToLatin[k.replace(" ", "")]
    }

    /** The Korean spelling, when the table knows this English artist. */
    fun korean(latin: String): String? {
        val k = key(latin)
        if (k.isEmpty()) return null
        latinToKo[k]?.let { return it }
        val bare = key(dev.lelonio.square.velo.data.ArtistNames.withoutChannel(latin))
        return latinToKo[bare] ?: latinToKo[bare.replace(" ", "")]
    }

    /** True when the whole query is one Korean artist name from the table. */
    fun isPureAlias(query: String): Boolean = latin(query) != null

    /** The other spellings of this artist from the table (both directions). */
    fun altNames(name: String): List<String> {
        val out = LinkedHashSet<String>()
        latin(name)?.let { out.add(it) }
        korean(name)?.let { out.add(it) }
        out.remove(name.trim())
        return out.toList()
    }

    /**
     * Every spelling worth comparing for an artist: the name itself, its table partner and
     * the letter-by-letter romanisation of a Korean name.
     */
    fun forms(name: String): List<String> {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return emptyList()
        val out = LinkedHashSet<String>()
        out.add(trimmed)
        latin(trimmed)?.let { out.add(it) }
        korean(trimmed)?.let { out.add(it) }
        val roman = OfficialAudio.romanize(trimmed).trim()
        if (roman.isNotEmpty()) out.add(roman)
        return out.toList()
    }

    /**
     * Extra search terms for a Korean artist query, longest alias first.
     *
     * "시스템 서울" -> ["System Seoul"]; "뉴진스 하이프 보이" -> ["NewJeans 하이프 보이"].
     * Empty when the query holds no name from the table.
     */
    fun dictionaryTerms(query: String): List<String> {
        val q = query.trim()
        if (q.isEmpty()) return emptyList()
        val lower = q.lowercase()
        val out = LinkedHashSet<String>()
        koToLatin.entries.sortedByDescending { it.key.length }.forEach { (ko, latin) ->
            if (ko.length >= 2 && lower.contains(ko)) {
                val replaced = lower.replace(ko, latin.lowercase()).trim()
                if (replaced.isNotEmpty() && replaced != lower) out.add(replaced)
            }
        }
        // Keep the original casing of the words that were typed when they can be recovered:
        // iTunes does not care about case, so the lowercased replacement is enough.
        return out.toList().take(2)
    }

    /** The romanised query for a Korean query with no table entry, else null. */
    fun romanTerm(query: String): String? {
        val q = query.trim()
        if (q.isEmpty() || q.none { it in '가'..'힣' }) return null
        val roman = OfficialAudio.romanize(q).trim().lowercase()
        return roman.takeIf { it.isNotEmpty() && it != q.lowercase() }
    }

    /** Every extra term worth asking iTunes for this query (table aliases, then romanisation). */
    fun searchTerms(query: String): List<String> {
        val out = LinkedHashSet<String>()
        out.addAll(dictionaryTerms(query))
        romanTerm(query)?.let { out.add(it) }
        out.remove(query.trim().lowercase())
        return out.toList()
    }

    /**
     * True when two spellings name the same artist: the same letters and digits once Hangul
     * is romanised, one containing the other (three letters or more), or a pair the table
     * links (시스템 서울 / System Seoul).
     */
    fun same(one: String, other: String): Boolean {
        if (one.isBlank() || other.isBlank()) return false
        val a = canonicalForms(one)
        val b = canonicalForms(other)
        if (a.isEmpty() || b.isEmpty()) return false
        if (a.any { it in b }) return true
        return a.any { x -> b.any { y -> val short = if (x.length <= y.length) x else y; val long = if (x.length <= y.length) y else x; short.length >= 3 && long.contains(short) } }
    }

    private fun canonicalForms(name: String): Set<String> {
        val out = LinkedHashSet<String>()
        fun add(value: String) {
            val c = compact(value)
            if (c.length >= 2) out.add(c)
        }
        add(name)
        latin(name)?.let { add(it) }
        korean(name)?.let { add(it) }
        return out
    }
}
