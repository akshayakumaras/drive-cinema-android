package com.drivecinema.app.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

data class HistoryEntry(
    val id: String,
    val title: String,
    val subtitle: String,
    val sourceType: String,
    val src: String,
    val currentTimeSec: Long,
    val durationSec: Long,
    val updatedAt: Long
)

class HistoryRepository(context: Context) {
    private val prefs = context.getSharedPreferences("drivecinema_prefs", Context.MODE_PRIVATE)

    fun getLocalHistory(): List<HistoryEntry> {
        val raw = prefs.getString("history_json", "[]") ?: "[]"
        return parseJsonArray(JSONArray(raw))
    }

    private fun saveLocalHistory(items: List<HistoryEntry>) {
        val arr = JSONArray()
        items.forEach { item ->
            arr.put(
                JSONObject().apply {
                    put("id", item.id)
                    put("title", item.title)
                    put("subtitle", item.subtitle)
                    put("sourceType", item.sourceType)
                    put("src", item.src)
                    put("currentTime", item.currentTimeSec)
                    put("duration", item.durationSec)
                    put("updatedAt", item.updatedAt)
                }
            )
        }
        prefs.edit().putString("history_json", arr.toString()).apply()
    }

    suspend fun fetchHistory(serverBaseUrl: String): List<HistoryEntry> = withContext(Dispatchers.IO) {
        if (serverBaseUrl.isBlank()) return@withContext getLocalHistory()
        try {
            val url = URL("${serverBaseUrl.trimEnd('/')}/api/history")
            val conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 5000
                readTimeout = 5000
            }
            if (conn.responseCode in 200..299) {
                val body = conn.inputStream.bufferedReader().readText()
                val items = parseJsonArray(JSONObject(body).optJSONArray("items") ?: JSONArray())
                saveLocalHistory(items)
                return@withContext items
            }
        } catch (_: Exception) {
        }
        getLocalHistory()
    }

    suspend fun saveProgress(entry: HistoryEntry, serverBaseUrl: String): List<HistoryEntry> =
        withContext(Dispatchers.IO) {
            val local = getLocalHistory().toMutableList()
            local.removeAll { it.id == entry.id }
            local.add(0, entry)
            val trimmed = local.take(50)
            saveLocalHistory(trimmed)

            if (serverBaseUrl.isNotBlank()) {
                try {
                    val url = URL("${serverBaseUrl.trimEnd('/')}/api/history")
                    val conn = (url.openConnection() as HttpURLConnection).apply {
                        requestMethod = "POST"
                        setRequestProperty("Content-Type", "application/json")
                        doOutput = true
                        connectTimeout = 5000
                        readTimeout = 5000
                    }
                    val payload = JSONObject().apply {
                        put("id", entry.id)
                        put("title", entry.title)
                        put("subtitle", entry.subtitle)
                        put("sourceType", entry.sourceType)
                        put("src", entry.src)
                        put("currentTime", entry.currentTimeSec)
                        put("duration", entry.durationSec)
                    }.toString()
                    conn.outputStream.use { it.write(payload.toByteArray()) }
                    if (conn.responseCode in 200..299) {
                        val body = conn.inputStream.bufferedReader().readText()
                        val items = parseJsonArray(JSONObject(body).optJSONArray("items") ?: JSONArray())
                        saveLocalHistory(items)
                        return@withContext items
                    }
                } catch (_: Exception) {
                }
            }
            trimmed
        }

    suspend fun deleteItem(id: String, serverBaseUrl: String): List<HistoryEntry> =
        withContext(Dispatchers.IO) {
            val updated = getLocalHistory().filterNot { it.id == id }
            saveLocalHistory(updated)
            if (serverBaseUrl.isNotBlank()) {
                try {
                    val encoded = URLEncoder.encode(id, "UTF-8")
                    val url = URL("${serverBaseUrl.trimEnd('/')}/api/history/$encoded")
                    (url.openConnection() as HttpURLConnection).apply {
                        requestMethod = "DELETE"
                        connectTimeout = 5000
                    }.responseCode
                } catch (_: Exception) {
                }
            }
            updated
        }

    suspend fun clearAll(serverBaseUrl: String): List<HistoryEntry> = withContext(Dispatchers.IO) {
        saveLocalHistory(emptyList())
        if (serverBaseUrl.isNotBlank()) {
            try {
                val url = URL("${serverBaseUrl.trimEnd('/')}/api/history")
                (url.openConnection() as HttpURLConnection).apply {
                    requestMethod = "DELETE"
                    connectTimeout = 5000
                }.responseCode
            } catch (_: Exception) {
            }
        }
        emptyList()
    }

    private fun parseJsonArray(arr: JSONArray): List<HistoryEntry> {
        val list = mutableListOf<HistoryEntry>()
        for (i in 0 until arr.length()) {
            val obj = arr.getJSONObject(i)
            list.add(
                HistoryEntry(
                    id = obj.optString("id"),
                    title = obj.optString("title", "Untitled"),
                    subtitle = obj.optString("subtitle", ""),
                    sourceType = obj.optString("sourceType", "drive"),
                    src = obj.optString("src"),
                    currentTimeSec = obj.optDouble("currentTime", 0.0).toLong(),
                    durationSec = obj.optDouble("duration", 0.0).toLong(),
                    updatedAt = obj.optLong("updatedAt", System.currentTimeMillis())
                )
            )
        }
        return list.sortedByDescending { it.updatedAt }
    }
}
