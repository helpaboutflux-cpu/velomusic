package dev.lelonio.square.update

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive

/** One installable VeloMusic Glass release, whichever source named it. */
data class GlassRelease(
    val version: String,
    val url: String,
    val bytes: Long,
    val notes: String,
)

/**
 * The two catalogues the self-updater reads: GitHub's release list of
 * `helpaboutflux-cpu/velomusic`, and the Velo Store catalogue on Pages.
 *
 * Both are parsed by pure functions so the rules can be checked without a
 * network: only tags that begin with `glass-v` count (the repository also
 * releases the ordinary VeloMusic as `v2.15.x`, and offering one of those to
 * this app would install a different app's build), the asset is the
 * `Haze-*.apk` one (or the older `VeloMusicGlass-*.apk`), and the newest
 * version wins by numeric order rather than by date or by string.
 */
object GlassReleases {

    private val json = Json { ignoreUnknownKeys = true }

    /** Every glass release in a `/releases` array, newest first. Other tags are dropped. */
    fun parseReleases(raw: String): List<GlassRelease> {
        val root = runCatching { json.parseToJsonElement(raw) as? JsonArray }.getOrNull() ?: return emptyList()
        val out = ArrayList<GlassRelease>()
        for (element in root) {
            val o = element as? JsonObject ?: continue
            val tag = o["tag_name"]?.jsonPrimitive?.content?.trim().orEmpty()
            if (!tag.startsWith(Updater.GLASS_TAG)) continue
            val version = tag.removePrefix(Updater.GLASS_TAG).trim().removePrefix("v")
            if (version.isEmpty()) continue
            val assets = (o["assets"] as? JsonArray)
                ?.filterIsInstance<JsonObject>()
                .orEmpty()
            fun assetNamed(predicate: (String) -> Boolean) = assets.firstOrNull { asset ->
                val name = asset["name"]?.jsonPrimitive?.content.orEmpty()
                predicate(name)
            }
            val chosen = Updater.GLASS_ASSET_PREFIXES.asSequence()
                .mapNotNull { prefix -> assetNamed { it.startsWith(prefix) && it.endsWith(".apk") } }
                .firstOrNull()
                ?: assetNamed { it.endsWith(".apk") }
                ?: continue
            val url = chosen["browser_download_url"]?.jsonPrimitive?.content?.takeIf { it.isNotBlank() }
                ?: continue
            val size = chosen["size"]?.jsonPrimitive?.content?.toLongOrNull() ?: 0L
            val notes = o["body"]?.jsonPrimitive?.content.orEmpty().trim()
            out.add(GlassRelease(version, url, size, notes))
        }
        return out.sortedWith { a, b -> if (Updater.isNewer(a.version, b.version)) -1 else if (Updater.isNewer(b.version, a.version)) 1 else 0 }
    }

    /** The newest glass release in a `/releases` array, or null when there is none. */
    fun newest(raw: String): GlassRelease? = parseReleases(raw).firstOrNull()

    /**
     * The `velomusic-glass` entry of the Velo Store's `apps.json`, as a release.
     * The store also carries other apps; only this id is read.
     */
    fun fromStore(raw: String): GlassRelease? {
        val root = runCatching { json.parseToJsonElement(raw) as? JsonObject }.getOrNull() ?: return null
        val apps = root["apps"] as? JsonArray ?: return null
        val entry = apps.filterIsInstance<JsonObject>().firstOrNull {
            it["id"]?.jsonPrimitive?.content == "velomusic-glass"
        } ?: return null
        val version = entry["versionName"]?.jsonPrimitive?.content?.trim().orEmpty().removePrefix("v")
        val url = entry["apkUrl"]?.jsonPrimitive?.content?.takeIf { it.isNotBlank() } ?: return null
        val size = entry["sizeBytes"]?.jsonPrimitive?.content?.toLongOrNull() ?: 0L
        val notes = entry["whatsNew"]?.jsonPrimitive?.content.orEmpty().trim()
        return if (version.isEmpty()) null else GlassRelease(version, url, size, notes)
    }
}
