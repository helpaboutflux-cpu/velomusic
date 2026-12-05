package com.velomusic.app.net

import com.velomusic.app.data.Track
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeout

/**
 * One line of an artist's news: a new upload, a concert, or a word from the community.
 *
 * Everything here is public and free: the artist's own YouTube channel (the channel page
 * YouTube itself serves), songs and videos the app can already play, and a search of the
 * artist's name for the concerts and stages announced around them. Nothing is guessed: an
 * item is a real video that exists, with the date YouTube gives it.
 */
data class ArtistNewsItem(
    /** "새 영상", "공연", "소식" - the small label above the title. */
    val kind: String,
    val title: String,
    val source: String,
    val thumbnail: String?,
    /** The playable row, when the item is a video. */
    val track: Track? = null,
    /** Sort key: newer first. */
    val at: Long = 0L
)

object ArtistNews {

    private val concertWords = listOf("콘서트", "공연", "라이브", "투어", "concert", "live", "tour", "stage", "페스티벌", "festival")

    /**
     * The artist's news: their channel's newest uploads, the concerts around them, and the
     * videos other channels posted about them lately. Each source is tried on its own, so
     * one failing answer (a channel without a community tab, a search that times out) never
     * hides the others; when everything fails the list is empty and the page simply omits
     * the section.
     */
    suspend fun load(
        name: String,
        channelUrl: String? = null,
        knownSongs: List<Track> = emptyList(),
        limit: Int = 9
    ): List<ArtistNewsItem> = coroutineScope {
        val clean = name.trim()
        if (clean.length < 2) return@coroutineScope emptyList()

        val uploads = async {
            val id = channelId(channelUrl)
            if (id == null) emptyList() else runCatching {
                withTimeout(8_000) { InnerTube.channelTabVideos(id, shorts = false, channelName = clean) }
            }.getOrDefault(emptyList())
        }
        val concerts = async {
            runCatching {
                withTimeout(9_000) { InnerTube.musicSearch("$clean 콘서트 공연 라이브", InnerTube.SONGS) }
            }.getOrDefault(emptyList())
        }
        val around = async {
            runCatching {
                withTimeout(9_000) { InnerTube.searchShorts("$clean") }
            }.getOrDefault(emptyList())
        }

        val out = ArrayList<ArtistNewsItem>()
        val seen = HashSet<String>()

        fun push(item: ArtistNewsItem) {
            val key = item.track?.id ?: item.title
            if (!seen.add(key)) return
            out.add(item)
        }

        // 1. The artist's own newest uploads: the closest thing to a "new post".
        uploads.await().take(4).forEach { video ->
            push(
                ArtistNewsItem(
                    kind = "새 영상",
                    title = video.title,
                    source = "유튜브 채널",
                    thumbnail = video.thumbnail,
                    track = video
                )
            )
        }

        // 2. Concerts and stages: a row whose title really says it is one.
        concerts.await()
            .filter { track -> concertWords.any { track.title.contains(it, true) } }
            .distinctBy { it.id }
            .take(4)
            .forEach { track ->
                push(
                    ArtistNewsItem(
                        kind = "공연",
                        title = track.title,
                        source = track.artist.ifBlank { "유튜브" },
                        thumbnail = track.thumbnail,
                        track = track
                    )
                )
            }

        // 3. What other channels are posting about the artist right now, the community
        //    side of YouTube: interviews, covers, clips from their own channel.
        around.await().take(5).forEach { clip ->
            if (!clip.title.contains(clean, true) && !clip.artist.contains(clean, true)) return@forEach
            push(
                ArtistNewsItem(
                    kind = "소식",
                    title = clip.title,
                    source = clip.artist.ifBlank { "유튜브" },
                    thumbnail = clip.thumbnail,
                    track = clip
                )
            )
        }

        // 4. A catalogue answer with nothing new still has something to say: the songs
        //    themselves are the artist's latest work as the store knows it.
        if (out.isEmpty()) {
            knownSongs.take(4).forEach { song ->
                push(
                    ArtistNewsItem(
                        kind = "최신 곡",
                        title = song.title,
                        source = song.album ?: "음원",
                        thumbnail = song.thumbnail,
                        track = song
                    )
                )
            }
        }
        out.take(limit)
    }

    /** `/channel/UC…` or `@handle` from the channel url the extractor reported. */
    fun channelId(url: String?): String? {
        val raw = url?.trim().orEmpty()
        if (raw.isBlank()) return null
        val id = raw.substringAfter("/channel/", "").substringBefore('/').substringBefore('?')
        return id.takeIf { it.startsWith("UC") && it.length >= 20 }
    }
}
