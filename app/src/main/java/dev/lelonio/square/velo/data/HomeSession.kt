package dev.lelonio.square.velo.data

/**
 * The home page this process has already built (v2.14.9).
 *
 * Leaving the app while a song plays keeps the process alive, and the next entry creates a
 * new Activity and a new view model while the old page - its shelves, covers and taste order -
 * is still in memory. Until now the new view model knew none of that and rebuilt the whole
 * page: the chart lookup, the genre mixes, the quick picks over the whole library, the
 * curated search. The listener felt it as the app being fine on a fresh start and stuttering
 * when reopened ("처음 키면 괜찮은데 앱을 껐다가 다시 들어가면 버벅거려").
 *
 * This holds the last built page for a short while so an Activity recreated inside that
 * window reuses it as it stands instead of rebuilding it. After the window, or on an
 * explicit force refresh, the network is asked again as before.
 */
object HomeSession {

    /** Re-entry inside this window reuses the page this process built. */
    const val REBUILD_MS = 90_000L

    /** How long the chart shelf is reused for across Activity recreation. */
    const val CHARTS_MS = 5 * 60_000L

    @Volatile
    var sections: List<MusicSection>? = null
        private set

    @Volatile
    var builtAt: Long = 0L
        private set

    @Volatile
    var charts: List<MusicSection>? = null
        private set

    @Volatile
    var chartsAt: Long = 0L
        private set

    fun remember(sections: List<MusicSection>, now: Long = System.currentTimeMillis()) {
        if (sections.isEmpty()) return
        this.sections = sections
        builtAt = now
    }

    fun rememberCharts(charts: List<MusicSection>, now: Long = System.currentTimeMillis()) {
        if (charts.isEmpty()) return
        this.charts = charts
        chartsAt = now
    }

    fun isFresh(now: Long = System.currentTimeMillis()): Boolean {
        val page = sections ?: return false
        val age = now - builtAt
        return page.isNotEmpty() && age in 0 until REBUILD_MS
    }

    fun chartsFresh(now: Long = System.currentTimeMillis()): Boolean {
        val rows = charts ?: return false
        val age = now - chartsAt
        return rows.isNotEmpty() && age in 0 until CHARTS_MS
    }

    /** The page when it is still fresh, else null. */
    fun recent(now: Long = System.currentTimeMillis()): List<MusicSection>? =
        if (isFresh(now)) sections else null

    /** Drops the remembered page: a forced refresh, or a test. */
    fun forget() {
        sections = null
        builtAt = 0L
        charts = null
        chartsAt = 0L
    }

    fun resetForTest() = forget()
}
