package com.drivecinema.app.drive

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

data class VideoItem(
    val id: String,
    val title: String,
    val subtitle: String,
    val streamUrl: String,
    val sourceType: String = "drive",
    val accessToken: String? = null,
    val externalSubtitles: List<SubtitleOption> = emptyList()
)

data class SubtitleOption(
    val id: String,
    val label: String,
    val url: String
)

object DriveHelper {
    private val FILE_D_REGEX = Regex("/d/([a-zA-Z0-9_-]{10,})")
    private val ID_PARAM_REGEX = Regex("[?&]id=([a-zA-Z0-9_-]{10,})")
    private val RAW_ID_REGEX = Regex("^[a-zA-Z0-9_-]{15,}$")

    fun extractDriveFileId(input: String): String? {
        val trimmed = input.trim()
        FILE_D_REGEX.find(trimmed)?.groupValues?.getOrNull(1)?.let { return it }
        ID_PARAM_REGEX.find(trimmed)?.groupValues?.getOrNull(1)?.let { return it }
        if (RAW_ID_REGEX.matches(trimmed)) return trimmed
        return null
    }

    fun buildStreamUrl(fileId: String, accessToken: String?, serverBaseUrl: String): String {
        return if (!accessToken.isNullOrBlank()) {
            "https://www.googleapis.com/drive/v3/files/${URLEncoder.encode(fileId, "UTF-8")}?alt=media"
        } else {
            // Direct Google Drive download URL (resolved in resolveDirectDriveUrl before playback)
            "https://drive.google.com/uc?export=download&id=${URLEncoder.encode(fileId, "UTF-8")}"
        }
    }

    /**
     * Resolves a public Google Drive URL directly on Android (handling large-file confirm/uuid tokens),
     * falling back to the Render proxy server if needed.
     */
    suspend fun resolvePlayableUrl(
        fileId: String,
        accessToken: String?,
        serverBaseUrl: String
    ): String = withContext(Dispatchers.IO) {
        if (!accessToken.isNullOrBlank()) {
            return@withContext "https://www.googleapis.com/drive/v3/files/${URLEncoder.encode(fileId, "UTF-8")}?alt=media"
        }

        try {
            val initialUrl = URL("https://drive.google.com/uc?export=download&id=${URLEncoder.encode(fileId, "UTF-8")}")
            val conn = (initialUrl.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36")
                setRequestProperty("Range", "bytes=0-4096")
                connectTimeout = 15000
                readTimeout = 15000
            }
            val ct = conn.contentType ?: ""
            if (!ct.contains("text/html", ignoreCase = true) && conn.responseCode in 200..299) {
                val finalUrl = conn.url.toString()
                conn.disconnect()
                return@withContext finalUrl
            }

            val html = conn.inputStream.bufferedReader().readText()
            conn.disconnect()

            val confirmRegex = Regex("""name="confirm"\s+value="([^"]+)"""")
            val confirmQueryRegex = Regex("""confirm=([0-9A-Za-z_-]+)""")
            val uuidRegex = Regex("""name="uuid"\s+value="([^"]+)"""")

            val confirm = confirmRegex.find(html)?.groupValues?.getOrNull(1)
                ?: confirmQueryRegex.find(html)?.groupValues?.getOrNull(1)
                ?: "t"
            val uuid = uuidRegex.find(html)?.groupValues?.getOrNull(1)

            val sb = StringBuilder("https://drive.usercontent.google.com/download?id=")
                .append(URLEncoder.encode(fileId, "UTF-8"))
                .append("&export=download&confirm=")
                .append(URLEncoder.encode(confirm, "UTF-8"))
            if (!uuid.isNullOrBlank()) {
                sb.append("&uuid=").append(URLEncoder.encode(uuid, "UTF-8"))
            }
            return@withContext sb.toString()
        } catch (_: Exception) {
            val cleanBase = serverBaseUrl.trimEnd('/')
            "$cleanBase/api/drive/stream/${URLEncoder.encode(fileId, "UTF-8")}"
        }
    }

    suspend fun listDriveVideos(accessToken: String): List<VideoItem> = withContext(Dispatchers.IO) {
        val q = URLEncoder.encode("mimeType contains 'video/' and trashed = false", "UTF-8")
        val fields = URLEncoder.encode("files(id,name,size,mimeType)", "UTF-8")
        val url = URL("https://www.googleapis.com/drive/v3/files?q=$q&fields=$fields&pageSize=100&orderBy=name")
        val conn = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            setRequestProperty("Authorization", "Bearer $accessToken")
            connectTimeout = 10000
            readTimeout = 10000
        }
        try {
            if (conn.responseCode !in 200..299) {
                throw IllegalStateException("Google Drive API error (${conn.responseCode})")
            }
            val body = conn.inputStream.bufferedReader().readText()
            val files = JSONObject(body).optJSONArray("files") ?: return@withContext emptyList()
            val result = mutableListOf<VideoItem>()
            for (i in 0 until files.length()) {
                val f = files.getJSONObject(i)
                val id = f.getString("id")
                val name = f.optString("name", "Drive Video")
                result.add(
                    VideoItem(
                        id = "drive-$id",
                        title = name,
                        subtitle = "Google Drive",
                        streamUrl = "https://www.googleapis.com/drive/v3/files/$id?alt=media",
                        sourceType = "drive",
                        accessToken = accessToken
                    )
                )
            }
            result
        } finally {
            conn.disconnect()
        }
    }

    val DEMO_VIDEOS = listOf(
        VideoItem(
            id = "demo-bbb",
            title = "Big Buck Bunny Trailer (Demo)",
            subtitle = "Demo Stream",
            streamUrl = "https://media.w3.org/2010/05/bunny/trailer.mp4",
            sourceType = "demo"
        ),
        VideoItem(
            id = "demo-sintel",
            title = "Sintel Trailer (Demo)",
            subtitle = "Demo Stream",
            streamUrl = "https://media.w3.org/2010/05/sintel/trailer.mp4",
            sourceType = "demo"
        ),
        VideoItem(
            id = "demo-flower",
            title = "Blooming Flower (Demo)",
            subtitle = "Demo Stream",
            streamUrl = "https://interactive-examples.mdn.mozilla.net/media/cc0-videos/flower.mp4",
            sourceType = "demo"
        )
    )
}
