package pl.multimusic

import com.metrolist.innertubex.InnerTube
import com.metrolist.innertubex.models.YouTubeClient
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.serialization.kotlinx.json.json
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import org.json.JSONArray
import org.json.JSONObject
import pl.multimusic.MusicProvider.Item
import pl.multimusic.MusicProvider.Kind
import pl.multimusic.MusicProvider.Stream

internal class InnerTubeProvider(http: OkHttpClient) : MusicProvider {
    private val client by lazy {
        InnerTube(HttpClient(OkHttp) {
            engine { preconfigured = http }
            install(ContentNegotiation) {
                json(Json { ignoreUnknownKeys = true; explicitNulls = false })
            }
        })
    }
    private val profile = YouTubeClient.WEB_REMIX

    override fun id() = "YouTube Music · InnerTubeX"
    override fun version() = "v0.13.2"

    override fun search(query: String, kind: Kind): List<Item> = runBlocking {
        val filter = when (kind) {
            Kind.TRACK -> "Eg-KAQwIARAAGAAgACgAMABqChAEEAUQAxAKEAk%3D"
            Kind.ALBUM -> "Eg-KAQwIABAAGAEgACgAMABqChAEEAUQAxAKEAk%3D"
            Kind.ARTIST -> "Eg-KAQwIABAAGAAgASgAMABqChAEEAUQAxAKEAk%3D"
            Kind.PLAYLIST -> "Eg-KAQwIABAAGAAgACgBMABqChAEEAUQAxAKEAk%3D"
        }
        parse(client.search(profile, query = query, params = filter, setLogin = false).json(), kind)
    }

    override fun contents(item: Item): List<Item> = runBlocking {
        if (item.kind() == Kind.TRACK) return@runBlocking listOf(item)
        parse(client.browse(profile, browseId = item.id(), setLogin = false).json(), Kind.TRACK)
    }

    override fun streams(track: Item): List<Stream> = runBlocking {
        val response = client.player(profile, track.id()).json()
        if (response.optJSONObject("playabilityStatus")?.optString("status") != "OK") {
            return@runBlocking emptyList()
        }
        val streaming = response.optJSONObject("streamingData") ?: return@runBlocking emptyList()
        val formats = streaming.optJSONArray("adaptiveFormats") ?: return@runBlocking emptyList()
        (0 until formats.length()).mapNotNull { index ->
            val format = formats.optJSONObject(index) ?: return@mapNotNull null
            val type = format.optString("mimeType")
            if (!type.startsWith("audio/") || format.has("drmFamilies") || format.has("licenseInfos")) {
                return@mapNotNull null
            }
            val url = format.optString("url").toHttpUrlOrNull() ?: return@mapNotNull null
            if (!url.isHttps || !url.host.endsWith(".googlevideo.com")) return@mapNotNull null
            val expires = url.queryParameter("expire")?.toLongOrNull()?.times(1000) ?: 0
            Stream(url.toString(), null, format.optInt("bitrate") / 1000, expires)
        }
    }

    private suspend fun HttpResponse.json(): JSONObject {
        if (status.value !in 200..299) throw SourceManager.HttpFailure(status.value)
        return JSONObject(bodyAsText())
    }

    private fun parse(response: JSONObject, kind: Kind): List<Item> {
        val found = linkedMapOf<String, Item>()
        fun walk(value: Any?) {
            if (found.size >= 30) return
            when (value) {
                is JSONArray -> for (i in 0 until value.length()) walk(value.opt(i))
                is JSONObject -> {
                    val renderer = value.optJSONObject("musicResponsiveListItemRenderer")
                    if (renderer == null) value.keys().forEachRemaining { walk(value.opt(it)) }
                    else readItem(renderer, kind)?.let { found.putIfAbsent(it.id(), it) }
                }
            }
        }
        walk(response.optJSONObject("contents"))
        return found.values.toList()
    }

    private fun readItem(value: JSONObject, kind: Kind): Item? {
        val columns = value.optJSONArray("flexColumns") ?: return null
        fun runs(index: Int): JSONArray? = columns.optJSONObject(index)
            ?.optJSONObject("musicResponsiveListItemFlexColumnRenderer")
            ?.optJSONObject("text")?.optJSONArray("runs")

        val titleRun = runs(0)?.optJSONObject(0) ?: return null
        val title = titleRun.optString("text")
        val endpoint = value.optJSONObject("navigationEndpoint")
            ?: titleRun.optJSONObject("navigationEndpoint")
        val browseId = endpoint?.optJSONObject("browseEndpoint")?.optString("browseId").orEmpty()
        val id = when (kind) {
            Kind.TRACK -> {
                val video = value.optJSONObject("playlistItemData")?.optString("videoId")
                    ?: endpoint?.optJSONObject("watchEndpoint")?.optString("videoId")
                video?.takeIf { it.matches(Regex("[A-Za-z0-9_-]{11}")) }
            }
            Kind.ALBUM -> browseId.takeIf { it.startsWith("MPRE") }
            Kind.ARTIST -> browseId.takeIf { it.startsWith("UC") }
            Kind.PLAYLIST -> browseId.takeIf { it.startsWith("VL") }
        } ?: return null
        if (title.isBlank()) return null
        val labels = runs(1)
        var artist = ""
        var seconds = 0L
        if (labels != null) for (i in 0 until labels.length()) {
            val label = labels.optJSONObject(i) ?: continue
            val text = label.optString("text")
            val parts = text.split(":")
            if (parts.size in 2..3 && parts.all { it.isNotEmpty() && it.all(Char::isDigit) }) {
                seconds = parts.fold(0L) { time, part -> time * 60 + (part.toIntOrNull() ?: 0) }
            }
            val labelId = label.optJSONObject("navigationEndpoint")?.optJSONObject("browseEndpoint")
                ?.optString("browseId").orEmpty()
            if (artist.isEmpty() && labelId.startsWith("UC")) artist = text
        }
        val thumbnails = value.optJSONObject("thumbnail")?.optJSONObject("musicThumbnailRenderer")
            ?.optJSONObject("thumbnail")?.optJSONArray("thumbnails")
        val art = thumbnails?.optJSONObject(thumbnails.length() - 1)?.optString("url").orEmpty()
        val path = when (kind) {
            Kind.TRACK -> "watch?v=$id"
            Kind.PLAYLIST -> "playlist?list=${id.removePrefix("VL")}"
            else -> "browse/$id"
        }
        return Item(id(), id, kind, title, artist, seconds, "", art, "https://music.youtube.com/$path")
    }
}
