package dev.lelonio.square.velo.data

import dev.lelonio.square.velo.VeloUris

import dev.lelonio.square.velo.net.Deezer
import dev.lelonio.square.velo.net.ITunes
import dev.lelonio.square.velo.net.OfficialAudio
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * The genre and mood stations the home and Radio tabs offer (v1.0.1).
 *
 * Apple's genre RSS feeds stopped answering, so the old `velo:genre:<itunes id>`
 * lists opened on "곡 없음". Each station now names where its songs come from:
 * Deezer's genre charts (free, no key), Apple's storefront charts, or a plain
 * catalogue search for the few (ballad, city pop, moods) no chart carries.
 *
 * Pure metadata plus one loader, so the station list and its addresses can be
 * checked without a network.
 */
data class VeloStation(
    val key: String,
    val name: String,
    /** The quiet line above or beside the name. */
    val strapline: String,
    val deezerGenres: List<Int> = emptyList(),
    val appleCountries: List<String> = emptyList(),
    val searchTerms: List<String> = emptyList(),
)

object VeloStations {

    val ALL: List<VeloStation> = listOf(
        VeloStation("kpop", "K-Pop · Pop", "인기", deezerGenres = listOf(132), appleCountries = listOf("kr")),
        VeloStation("hiphop", "힙합 · R&B", "차트", deezerGenres = listOf(116, 165)),
        VeloStation("ballad", "발라드", "모음", searchTerms = listOf("발라드", "korean ballad")),
        VeloStation("rock", "락", "차트", deezerGenres = listOf(152)),
        VeloStation("pop", "팝", "글로벌", deezerGenres = listOf(132), appleCountries = listOf("us")),
        VeloStation("jpop", "J-Pop", "차트", appleCountries = listOf("jp"), searchTerms = listOf("J-Pop")),
        VeloStation("indie", "인디 · 시티팝", "무드", deezerGenres = listOf(85), searchTerms = listOf("city pop")),
        VeloStation("dance", "댄스 · 일렉트로닉", "차트", deezerGenres = listOf(113, 106)),
        VeloStation("jazz", "재즈", "차트", deezerGenres = listOf(129)),
        VeloStation("dawn", "새벽", "무드", searchTerms = listOf("새벽 감성", "late night chill")),
        VeloStation("focus", "집중", "무드", searchTerms = listOf("집중 음악", "lofi study")),
        VeloStation("drive", "드라이브", "무드", searchTerms = listOf("드라이브 노래", "driving playlist")),
    )

    fun byKey(key: String): VeloStation? = ALL.firstOrNull { it.key == key }

    /** The address a station's page and card carry. */
    fun uri(key: String): String = VeloUris.mix(key)

    /** The station a `velo:mix:` uri names, or null for an older `velo:genre:` id. */
    fun of(uri: String): VeloStation? = when {
        uri.startsWith(VeloUris.MIX) -> byKey(VeloUris.mixKey(uri))
        else -> null
    }

    /** The legacy home genre tiles' numeric ids, mapped onto the station keys. */
    val LEGACY_GENRES: Map<Int, String> = mapOf(
        14 to "kpop",
        18 to "hiphop",
        21 to "rock",
        17 to "dance",
        7 to "dance",
        11 to "jazz",
    )

    /**
     * Fills a station: the charts first, then the searches, then the global
     * chart as a last resort, de-duplicated by song and stripped of stage cuts
     * and instrumentals the way every other list here is.
     */
    suspend fun load(station: VeloStation, limit: Int = 25): List<Track> = withContext(Dispatchers.IO) {
        val collected = ArrayList<Track>()
        val seen = HashSet<String>()
        fun addAll(rows: List<Track>) {
            rows.forEach { row ->
                if (row.title.isBlank() || row.artist.isBlank()) return@forEach
                if (OfficialAudio.isStage(row.title, row.artist, station.name)) return@forEach
                if (OfficialAudio.isInstrumental(row.title, row.artist, station.name)) return@forEach
                val key = SongIdentity.key(row)
                if (seen.add(key)) collected.add(row)
            }
        }

        coroutineScope {
            val chartJobs = ArrayList<kotlinx.coroutines.Deferred<List<Track>>>()
            station.appleCountries.forEach { country ->
                chartJobs += async {
                    runCatching { withTimeoutOrNull(6_000) { ITunes.topSongsIn(country, 30) } }
                        .getOrNull().orEmpty()
                }
            }
            station.deezerGenres.forEach { genre ->
                chartJobs += async {
                    runCatching { withTimeoutOrNull(6_000) { Deezer.chartTracks(genre, 30) } }
                        .getOrNull().orEmpty()
                }
            }
            chartJobs.awaitAll().forEach(::addAll)
        }

        if (collected.size < limit) {
            coroutineScope {
                val searchJobs = station.searchTerms.map { term ->
                    async {
                        val itunes = runCatching { withTimeoutOrNull(5_000) { ITunes.search(term, 25) } }
                            .getOrNull().orEmpty()
                        if (itunes.isNotEmpty()) itunes
                        else runCatching { withTimeoutOrNull(5_000) { Deezer.search(term, 25) } }
                            .getOrNull().orEmpty()
                    }
                }
                searchJobs.awaitAll().forEach(::addAll)
            }
        }
        if (collected.size < 8) {
            addAll(
                runCatching { withTimeoutOrNull(5_000) { Deezer.chartTracks(0, 30) } }
                    .getOrNull().orEmpty(),
            )
        }

        collected.take(limit)
    }
}
