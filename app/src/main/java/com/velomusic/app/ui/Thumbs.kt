package com.velomusic.app.ui

/**
 * Thumbnail resolution, in two sizes (v1.1.5).
 *
 * Large artwork — the artist hero, a playlist's big cover, album art, the player's cover
 * and the media notification — asks for the sharpest still YouTube has: `maxresdefault`
 * (1280x720) when the upload had a master that large, stepping down to `sddefault` then
 * `hqdefault`, and a 1080px square from Google's photo CDN, so a cover is never a 160px
 * avatar stretched across the screen again.
 *
 * Rows and small cards (44–58dp) keep the light `hqdefault` still (480x360) and a 240px
 * avatar: sharp at that size and a fraction of the bytes, which is what VeloMusic Lite
 * saves data for.
 *
 * Each size has its own address, and that address is also the cache key ([cacheKey]), so a
 * small still remembered by a row can never be served in the place of a hero or player
 * cover. A v1.1.4 low-resolution cache entry lives under the old `mqdefault`/`=s160` url
 * and is simply never asked for again.
 */
object Thumbs {

    /** Which place an image is drawn in: a list row/card, or a big cover. */
    enum class Tier { LIST, LARGE }

    /** Stills the server already refused in this process, so they are not asked for twice. */
    private val broken = java.util.Collections.synchronizedSet(HashSet<String>())

    private val ytImage = Regex("""i\.ytimg\.com/vi/([\w-]+)/""")
    private val googleSize = Regex("""=([swh])\d+(-[^=]*)?$""")

    /** The sharpest form of a thumbnail url for [tier]. Defaults to the large cover. */
    fun highRes(url: String?, tier: Tier = Tier.LARGE): String? {
        if (url.isNullOrBlank()) return null
        val yt = ytImage.find(url)
        if (yt != null) {
            val still = when (tier) {
                Tier.LARGE -> "maxresdefault"
                Tier.LIST -> "hqdefault"
            }
            return ytStill(yt.groupValues[1], still)
        }
        if (url.contains("yt3.ggpht.com") || url.contains("yt3.googleusercontent.com")) {
            return googleSize.replace(url, channelAvatar(tier))
        }
        if (url.contains("googleusercontent.com") || url.contains("ggpht.com")) {
            return googleSize.replace(url, photoSize(tier))
        }
        return url
    }

    /**
     * Every version worth trying for [url] in [tier], sharpest first. URLs the server
     * already said no to are left out, and a video whose HD still is missing starts
     * straight at `sddefault` the next time it is drawn.
     */
    fun ladder(url: String?, tier: Tier = Tier.LARGE): List<String> {
        if (url.isNullOrBlank()) return emptyList()
        val yt = ytImage.find(url)
        val all = if (yt != null) {
            val id = yt.groupValues[1]
            when (tier) {
                Tier.LARGE -> listOf(
                    ytStill(id, "maxresdefault"),
                    ytStill(id, "sddefault"),
                    ytStill(id, "hqdefault")
                )
                Tier.LIST -> listOf(
                    ytStill(id, "hqdefault"),
                    ytStill(id, "mqdefault")
                )
            }
        } else if (url.contains("googleusercontent.com") || url.contains("ggpht.com")) {
            val yt3 = url.contains("yt3.ggpht.com") || url.contains("yt3.googleusercontent.com")
            val sizes = when (tier) {
                Tier.LARGE -> listOf(1080, 512, 240)
                Tier.LIST -> listOf(240, 160)
            }
            (sizes.map { size ->
                if (yt3) googleSize.replace(url, "=s$size-c-k-c0x00ffffff-no-rj")
                else googleSize.replace(url, "=w$size-h$size-l90-rj")
            } + url).distinct()
        } else {
            listOfNotNull(highRes(url, tier), url).distinct()
        }
        val usable = all.distinct().filterNot { broken.contains(it) }
        return if (usable.isNotEmpty()) usable else listOfNotNull(all.lastOrNull())
    }

    /**
     * The key a cover is cached under. The two tiers have different addresses, so the low
     * still a row loaded is never reused in a hero or player slot (and the other way round).
     */
    fun cacheKey(url: String?, tier: Tier = Tier.LARGE): String? {
        if (url.isNullOrBlank()) return null
        return highRes(url, tier) ?: url
    }

    fun markBroken(url: String) {
        broken.add(url)
    }

    /** A channel avatar: 1080 for a hero/list header, 240 for a small round face. */
    private fun channelAvatar(tier: Tier): String = when (tier) {
        Tier.LARGE -> "=s1080-c-k-c0x00ffffff-no-rj"
        Tier.LIST -> "=s240-c-k-c0x00ffffff-no-rj"
    }

    /** YouTube Music / Google photo artwork: 1080 square for a cover, 240 for a row. */
    private fun photoSize(tier: Tier): String = when (tier) {
        Tier.LARGE -> "=w1080-h1080-l90-rj"
        Tier.LIST -> "=w240-h240-l90-rj"
    }

    private fun ytStill(id: String, name: String) = "https://i.ytimg.com/vi/$id/$name.jpg"
}
