package dev.lelonio.square.velo.net

import dev.lelonio.square.velo.data.Track

/**
 * One line of an artist's news: a concert announcement, or a word from the artist's own
 * official channel.
 *
 * An item is only ever real: it names the date and the place of a concert, or it links the
 * post the artist published. Nothing here is guessed from a search result.
 */
data class ArtistNewsItem(
    /** "공연", "공식 소식" - the small label above the title. */
    val kind: String,
    val title: String,
    val source: String,
    val thumbnail: String?,
    /** The playable row, when the item is a video. */
    val track: Track? = null,
    /** Sort key: newer first. */
    val at: Long = 0L
)

/**
 * The artist's real news, and only that.
 *
 * v2.0.2's page filled its 소식·공연 shelf from three searches: the channel's newest
 * uploads, a YouTube search for "<artist> 콘서트 공연 라이브", and the shorts posted around
 * the name. None of those is a concert announcement or an official SNS post - a stage clip
 * that happens to carry the word 라이브 is not a tour date, and a fan's short is not the
 * artist speaking. The listener asked for the shelf to be shown only when there is real
 * news, so nothing is returned while the app has no source it can vouch for: there is no
 * ticketing feed and no connected official SNS account. The page then draws no shelf at
 * all instead of a shelf of guesses (v2.1.0).
 *
 * When a real source is added, its items come back from here and the artist page already
 * knows how to draw them.
 */
object ArtistNews {

    /** The artist's verified news for this build: nothing, because no source verifies it. */
    @Suppress("UNUSED_PARAMETER")
    suspend fun load(
        name: String,
        channelUrl: String? = null,
        knownSongs: List<Track> = emptyList(),
        limit: Int = 9
    ): List<ArtistNewsItem> = emptyList()

    /** `/channel/UC…` or `@handle` from the channel url the extractor reported. */
    fun channelId(url: String?): String? {
        val raw = url?.trim().orEmpty()
        if (raw.isBlank()) return null
        val id = raw.substringAfter("/channel/", "").substringBefore('/').substringBefore('?')
        return id.takeIf { it.startsWith("UC") && it.length >= 20 }
    }

    /** Whether a shelf of news should be drawn: only when there is something real to show. */
    fun showsShelf(items: List<ArtistNewsItem>): Boolean = items.isNotEmpty()
}
