package com.velomusic.app.data

/**
 * v2.15.35: the Music tab search's own two chips - 전체 · 유튜브.
 *
 * 전체 keeps what the Music search has always shown (official store / YouTube Music
 * catalogue rows). YouTube video results are NOT mixed into it: they come only when the
 * listener taps the 유튜브 chip, and picking one there starts audio-only from 0:00.
 */
enum class MusicSearchTab(val label: String) {
    ALL("전체"),
    YOUTUBE("유튜브");

    companion object {
        fun of(name: String?): MusicSearchTab = entries.firstOrNull { it.name == name } ?: ALL
    }
}

object MusicSearchTabRule {

    /** The rows one chip shows. 전체 never receives a YouTube video row. */
    fun rowsFor(tab: MusicSearchTab, music: List<Track>, youtube: List<Track>): List<Track> =
        if (tab == MusicSearchTab.YOUTUBE) youtube else music

    /** The 유튜브 chip's result plays audio-only from the very start (never the video player). */
    fun startsAudioOnly(tab: MusicSearchTab): Boolean = tab == MusicSearchTab.YOUTUBE

    /** YouTube is asked only after the listener chose the 유튜브 chip and pressed search. */
    fun shouldLoadYoutube(tab: MusicSearchTab, submitted: Boolean, query: String): Boolean =
        tab == MusicSearchTab.YOUTUBE && submitted && query.isNotBlank()
}
