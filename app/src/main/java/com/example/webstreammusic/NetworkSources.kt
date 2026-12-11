package com.example.webstreammusic

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

private val RADIO_HOSTS = listOf(
    "https://de1.api.radio-browser.info",
    "https://nl1.api.radio-browser.info",
    "https://at1.api.radio-browser.info"
)

suspend fun httpGet(urlString: String): String = withContext(Dispatchers.IO) {
    val conn = (URL(urlString).openConnection() as HttpURLConnection).apply {
        requestMethod = "GET"
        connectTimeout = 10000
        readTimeout = 10000
        setRequestProperty("User-Agent", "WebStreamMusic/2.0 (GalaxyA06)")
    }
    conn.inputStream.bufferedReader().use { it.readText() }
}

private suspend fun fetchRadioWithFallback(path: String): String {
    for (host in RADIO_HOSTS) {
        try {
            return httpGet(host + path)
        } catch (_: Exception) {
        }
    }
    return "[]"
}

suspend fun searchRadioStations(query: String): List<WebTrack> = try {
    val encoded = URLEncoder.encode(query.trim(), "UTF-8")
    val json = fetchRadioWithFallback(
        "/json/stations/search?name=$encoded&limit=35&hidebroken=true&order=clickcount&reverse=true"
    )
    parseRadioJson(json)
} catch (_: Exception) {
    emptyList()
}

suspend fun fetchBangladeshRadio(): List<WebTrack> = try {
    val json = fetchRadioWithFallback(
        "/json/stations/bycountrycodeexact/BD?limit=35&hidebroken=true&order=clickcount&reverse=true"
    )
    parseRadioJson(json)
} catch (_: Exception) {
    emptyList()
}

private fun parseRadioJson(json: String): List<WebTrack> {
    val array = JSONArray(json)
    val list = mutableListOf<WebTrack>()
    for (i in 0 until array.length()) {
        val obj = array.getJSONObject(i)
        val url = obj.optString("url_resolved").ifBlank { obj.optString("url") }
        val name = obj.optString("name", "Radio Station").trim()
        val country = obj.optString("country", "Web Radio")
        val codec = obj.optString("codec", "")
        val favicon = obj.optString("favicon").ifBlank { null }
        if (url.isNotBlank()) {
            list.add(
                WebTrack(
                    title = name,
                    subtitle = if (codec.isNotBlank()) "$country • $codec" else country,
                    streamUrl = url,
                    artworkUrl = favicon,
                    isRadio = true
                )
            )
        }
    }
    return list
}

suspend fun searchAudiusTracks(query: String): List<WebTrack> = try {
    val encoded = URLEncoder.encode(query.trim(), "UTF-8")
    parseAudiusJson(httpGet("https://api.audius.co/v1/tracks/search?query=$encoded&app_name=WebStreamA06"))
} catch (_: Exception) {
    emptyList()
}

suspend fun fetchTrendingAudius(): List<WebTrack> = try {
    parseAudiusJson(httpGet("https://api.audius.co/v1/tracks/trending?limit=30&app_name=WebStreamA06"))
} catch (_: Exception) {
    emptyList()
}

private fun parseAudiusJson(raw: String): List<WebTrack> {
    val data = JSONObject(raw).optJSONArray("data") ?: return emptyList()
    val list = mutableListOf<WebTrack>()
    for (i in 0 until data.length()) {
        val obj = data.getJSONObject(i)
        val id = obj.optString("id")
        val title = obj.optString("title", "Unknown Track")
        val artist = obj.optJSONObject("user")?.optString("name", "Audius Artist") ?: "Audius"
        val artObj = obj.optJSONObject("artwork")
        val artUrl = artObj?.optString("480x480")?.ifBlank { artObj.optString("150x150") }
        val streamable = obj.optBoolean("is_streamable", true)
        if (id.isNotBlank() && streamable) {
            list.add(
                WebTrack(
                    title = title,
                    subtitle = artist,
                    streamUrl = "https://api.audius.co/v1/tracks/$id/stream?app_name=WebStreamA06",
                    artworkUrl = artUrl,
                    isRadio = false
                )
            )
        }
    }
    return list
}
