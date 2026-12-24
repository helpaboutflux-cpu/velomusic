package dev.lelonio.square.velo.data

/**
 * The one-tap playlist: the song that is playing plus the recommendations queued behind it,
 * saved as one new playlist. Kept pure so the order and the de-duplication are tested.
 */
object PlaylistBuilder {

    const val MAX_TRACKS = 30

    fun tracks(current: Track?, upcoming: List<Track>, max: Int = MAX_TRACKS): List<Track> {
        val all = ArrayList<Track>()
        if (current != null) all.add(current)
        all.addAll(upcoming)
        return all
            .filter { it.title.isNotBlank() && (it.id.isNotBlank() || it.isLocal) }
            .distinctBy { if (it.isLocal) "local:" + it.localPath else it.id }
            .take(max)
    }

    /** "SUPADOPA 믹스" - the song's own name, nothing about the listener in it. */
    fun name(current: Track?): String {
        val title = current?.title?.trim().orEmpty()
        return if (title.isEmpty()) "지금 재생 믹스" else "$title 믹스"
    }
}
