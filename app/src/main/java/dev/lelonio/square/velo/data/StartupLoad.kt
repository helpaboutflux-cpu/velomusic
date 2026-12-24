package dev.lelonio.square.velo.data

/**
 * How the home fills itself when the app is opened (v2.9.2).
 *
 * The listener's own words: "처음 로딩은 한번에 다 불러오느라 느린거 같네 설정에서 선택할 수
 * 있게 해줘". Both ways exist and both are honest, so the choice is theirs:
 *
 *  - [Progressive] puts what this device already knows on the screen first - 오늘의 믹스,
 *    the songs played lately, 빠르게 선택 - and lets 지금 인기 and the remaining shelves
 *    arrive behind it. The first screen is there in a fraction of a second, and the page
 *    grows into place instead of waiting for the slowest network answer.
 *  - [Together] is how the app behaved until v2.9.1: every source is asked at once and the
 *    page is drawn once, whole. Nothing appears and then moves, at the cost of a longer
 *    wait on a slow network.
 *
 * The pure half lives in [StartupLoad] so the branch is checked without a device.
 */
enum class StartupLoadMode(val label: String, val detail: String) {
    Progressive(
        "나눠 불러오기 (빠른 시작)",
        "이 기기에 있는 곡부터 먼저 띄우고, 나머지 섹션은 뒤에서 차례로 채웁니다"
    ),
    Together(
        "한 번에 모두 불러오기",
        "처음 진입할 때 홈의 모든 섹션을 한 번에 받아 그리고, 그 뒤에는 그대로 둡니다"
    );

    companion object {
        /** The default: the first screen is what the listener is waiting for. */
        fun of(name: String?): StartupLoadMode =
            entries.firstOrNull { it.name == name?.trim() } ?: Progressive
    }
}

/**
 * The home's first screen under each [StartupLoadMode].
 *
 * Pure, so the rule the page follows is the rule the tests read: 나눠 불러오기 publishes the
 * rows that need no network first and the rest as they answer, and 한 번에 모두 publishes one
 * page at the end.
 */
object StartupLoad {

    /** Whether [mode] may put rows on the screen before every source has answered. */
    fun publishesEarly(mode: StartupLoadMode): Boolean = mode == StartupLoadMode.Progressive

    /**
     * The stages the page is drawn in, in order, each one a complete page.
     *
     * [first] is what the device can draw at once (빠르게 선택), [second] what the first
     * network answer adds (지금 인기), [rest] everything else. Together gives one stage; a
     * stage that adds nothing is left out so the page is never redrawn for no reason.
     */
    fun stages(
        mode: StartupLoadMode,
        first: List<MusicSection>,
        second: List<MusicSection> = emptyList(),
        rest: List<MusicSection> = emptyList()
    ): List<List<MusicSection>> {
        val one = first + second + rest
        if (mode == StartupLoadMode.Together) return listOf(one)
        val out = ArrayList<List<MusicSection>>(3)
        var page = first
        if (page.isNotEmpty()) out.add(page)
        if (second.isNotEmpty()) {
            page = page + second
            out.add(page)
        }
        if (rest.isNotEmpty()) {
            page = page + rest
            out.add(page)
        }
        return if (out.isEmpty()) listOf(one) else out
    }

    /** The last stage of [stages], which is the whole page. */
    fun whole(mode: StartupLoadMode, first: List<MusicSection>, second: List<MusicSection>, rest: List<MusicSection>): List<MusicSection> =
        stages(mode, first, second, rest).lastOrNull().orEmpty()
}

/**
 * The rows the home always has a place for, in page order (v2.9.2).
 *
 * The listener asked for the page to keep its shape while it fills: "한번에 다 불러오지
 * 못해도 항목은 표시해줘 항목에서 불러오는 중 을 표시하더라도". So these titles are laid
 * down as placeholders at the first draw, each one filled by its own answer, and a row that
 * answers with nothing is dropped when the load finishes.
 */
object HomeRows {
    /** The songs this device already knows; drawn from the library with no network. */
    const val QUICK = "빠르게 선택"

    /** The songs people are playing now (or the chart, when that answer is the first one). */
    const val HOT = "지금 인기"

    /** The curated playlists, rebuilt every launch. */
    const val CURATED = "큐레이션 플레이리스트"

    /** The YouTube side, when it answers inside the page's budget. */
    const val TRENDING = "지금 뜨는 영상"

    /** The five genre mixes of the catalogue. */
    val GENRES = listOf("K-POP 믹스", "팝 믹스", "힙합 믹스", "R&B 믹스", "댄스 믹스")

    /** Every row a launch always draws, in the order a first screen shows them. */
    val fixed: List<String> = listOf(QUICK, HOT) + GENRES + listOf(CURATED, TRENDING)

    /** The placeholders of [titles], each one a titled row with no songs yet. */
    fun placeholders(titles: List<String> = fixed): List<MusicSection> =
        titles.distinct().map { MusicSection(title = it, loading = true) }
}
