package dev.lelonio.square.velo.data

import dev.lelonio.square.velo.net.OfficialAudio

/**
 * Whether a saved row or a listen is a song at all.
 *
 * The statistics and Moment are about music. A YouTube video the listener opened in the
 * 유튜브 tab, a clip about a song, a vlog with music in it - those are watches, not listens,
 * and they were counted in "이번 달 좋아요" and in the lists of the most played (the
 * listener's report, v2.10.0). Only the app's own music rows and uploads it can vouch for
 * are songs here.
 */
object OfficialMusic {

    /** A library row: a local file, a catalogue song, or an official upload of one. */
    fun isSong(track: Track): Boolean {
        if (track.isLocal) return true
        if (track.kind != TrackKind.MUSIC) return false
        // A catalogue row (its id is the store's) is a released song by construction.
        if (track.id.startsWith("itunes:")) return true
        if (track.id.length != 11) return true
        val channel = track.sourceChannel.orEmpty()
        // A YouTube Music row carries no channel and only ever holds released songs.
        if (channel.isBlank()) return true
        // v2.15.12: judged against its own title, so a version-titled song is not refused.
        return OfficialAudio.isOfficialMusic(track.title, channel, track.artist, track.title)
    }

    /** A listen: what kind of row was heard, and whose upload it was. */
    fun isSong(event: PlayEvent): Boolean {
        if (event.kind != TrackKind.MUSIC.name) return false
        // A saved listen of a catalogue or local row carries no uploader.
        if (event.trackId.length != 11) return true
        // v2.15.12: judged against its own title - "Luo Lei (Douyin Remix)" is a song.
        return OfficialAudio.isOfficialMusic(event.title, event.artist, event.artist, event.title)
    }

    /** The listens that are music, for a list of events. */
    fun songs(events: List<PlayEvent>): List<PlayEvent> = events.filter { isSong(it) }
}
