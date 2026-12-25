package com.velomusic.app.net

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.downloader.Request as NpeRequest
import org.schabi.newpipe.extractor.downloader.Response as NpeResponse
import java.util.concurrent.TimeUnit

/**
 * NewPipeExtractor needs a Downloader. It reuses the shared OkHttp client so the
 * YouTube cookies picked up by [Http] are sent along.
 */
class NpeDownloader : Downloader() {

    override fun execute(request: NpeRequest): NpeResponse {
        val builder = Request.Builder().url(request.url())
        var hasAgent = false
        var hasLanguage = false
        request.headers().forEach { (name, values) ->
            if (name.equals("User-Agent", ignoreCase = true)) hasAgent = true
            if (name.equals("Accept-Language", ignoreCase = true)) hasLanguage = true
            values.forEach { value -> builder.addHeader(name, value) }
        }
        // The extractor leaves the agent to the downloader. Sending none gets the
        // player call answered without a usably signed stream url, so use one agent
        // for everything that goes through here.
        if (!hasAgent) builder.header("User-Agent", YouTubeSource.NPE_USER_AGENT)
        // v2.15.14: Korean first on every extractor call, so a translated title comes back
        // in Korean instead of its English spelling.
        if (!hasLanguage) builder.header("Accept-Language", InnerTube.KOREAN_ACCEPT_LANGUAGE)
        val data = request.dataToSend()
        val method = request.httpMethod().uppercase()
        when {
            method == "POST" -> builder.post(
                (data ?: ByteArray(0)).toRequestBody("application/json".toMediaType())
            )
            method == "HEAD" -> builder.head()
            else -> builder.get()
        }
        Http.client.newCall(builder.build()).execute().use { resp ->
            return NpeResponse(
                resp.code,
                resp.message,
                resp.headers.toMultimap(),
                resp.body?.string().orEmpty(),
                resp.request.url.toString()
            )
        }
    }
}
