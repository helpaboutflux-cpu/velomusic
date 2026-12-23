package com.velomusic.app.ui

/**
 * Thumbnail resolution.
 *
 * YouTube serves a fixed set of stills per video: `maxresdefault` (1280x720) only when the
 * upload had a master that large, `sddefault` (640x480) for almost everything, and
 * `hqdefault` (480x360) always. Lists and the player ask for the sharpest one first and step
 * down only when the server refuses it, so a cover is never a 480 pixel still stretched
 * across the screen again. Google's photo CDN (YouTube Music artwork, channel avatars)
 * takes its size from a `=w..-h..` suffix, which is raised the same way.
 */
object Thumbs {

    /** Stills the server already refused in this process, so they are not asked for twice. */
    private val broken = java.util.Collections.synchronizedSet(HashSet<String>())

    private val ytImage = Regex("""i\.ytimg\.com/vi/([\w-]+)/""")
    private val googleSize = Regex("""=([swh])\d+(-[^=]*)?$""")

    /** The sharpest form of a thumbnail url. */
    fun highRes(url: String?): String? {
        if (url.isNullOrBlank()) return null
        val yt = ytImage.find(url)
        // VeloMusic Lite (v1.0.0): every cover is the compact 320x180 still, not the
        // 1280x720 master. Roughly a tenth of the bytes per row for the same picture.
        if (yt != null) return ytStill(yt.groupValues[1], "mqdefault")
        if (url.contains("yt3.ggpht.com") || url.contains("yt3.googleusercontent.com")) {
            return googleSize.replace(url, "=s160-c-k-c0x00ffffff-no-rj")
        }
        if (url.contains("googleusercontent.com") || url.contains("ggpht.com")) {
            return googleSize.replace(url, "=w320-h320-l80-rj")
        }
        return url
    }

    /**
     * Every version worth trying for [url], sharpest first. URLs the server already said no
     * to are left out, and a video whose HD still is missing starts straight at `sddefault`
     * the next time it is drawn.
     */
    fun ladder(url: String?): List<String> {
        if (url.isNullOrBlank()) return emptyList()
        val yt = ytImage.find(url)
        val all = if (yt != null) {
            val id = yt.groupValues[1]
            listOf(
                ytStill(id, "mqdefault"),
                ytStill(id, "default"),
                ytStill(id, "hqdefault")
            )
        } else {
            listOfNotNull(highRes(url), url)
        }
        val usable = all.distinct().filterNot { broken.contains(it) }
        return if (usable.isNotEmpty()) usable else listOfNotNull(all.lastOrNull())
    }

    fun markBroken(url: String) {
        broken.add(url)
    }

    private fun ytStill(id: String, name: String) = "https://i.ytimg.com/vi/$id/$name.jpg"
}
