package dev.lelonio.square.velo.data

import org.json.JSONObject

/**
 * The pieces of VeloMusic's RemoteControl that the LK sync document
 * (`velomusic:v1`) shares: the queue-row cap and the queue row itself.
 */
object RemoteControl {
    const val MAX_QUEUE_ROWS = 60
}

data class RemoteQueueEntry(
    val id: String,
    val title: String,
    val artist: String = "",
    val thumbnail: String? = null,
    val durationSec: Long = 0L,
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("title", title)
        put("artist", artist)
        if (thumbnail != null) put("thumbnail", thumbnail)
        put("dur", durationSec)
    }

    fun asTrack(): Track = Track(id = id, title = title, artist = artist, thumbnail = thumbnail, durationSec = durationSec)

    companion object {
        fun fromJson(o: JSONObject?): RemoteQueueEntry? {
            if (o == null) return null
            val title = o.optString("title")
            val id = o.optString("id")
            if (title.isBlank() && id.isBlank()) return null
            return RemoteQueueEntry(
                id = id,
                title = title,
                artist = o.optString("artist"),
                thumbnail = o.optString("thumbnail").takeIf { it.isNotBlank() },
                durationSec = o.optLong("dur"),
            )
        }
    }
}
