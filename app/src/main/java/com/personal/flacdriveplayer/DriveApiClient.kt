package com.personal.flacdriveplayer

import com.google.gson.Gson
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

object DriveApiClient {
    private val gson = Gson()

    private class HttpStatusException(val code: Int) : Exception("HTTP ошибка: $code")

    // Повторяем только то, что может измениться само: обрыв связи или временная ошибка сервера.
    private fun isTransient(e: Exception): Boolean =
        e is IOException || (e is HttpStatusException && (e.code == 429 || e.code >= 500))

    private suspend fun fetchWithRetry(urlString: String, maxRetries: Int = 2): String {
        for (attempt in 0..maxRetries) {
            try {
                return withContext(Dispatchers.IO) {
                    val url = URL(urlString)
                    val conn = (url.openConnection() as HttpURLConnection).apply {
                        instanceFollowRedirects = true
                        connectTimeout = 15000
                        readTimeout = 20000
                        requestMethod = "GET"
                    }
                    val code = conn.responseCode
                    if (code in 200..299) {
                        conn.inputStream.bufferedReader().use { it.readText() }
                    } else {
                        throw HttpStatusException(code)
                    }
                }
            } catch (e: Exception) {
                if (!isTransient(e) || attempt == maxRetries) throw e
                delay(1000L * (attempt + 1))
            }
        }
        throw Exception("Неизвестная ошибка сети")
    }

    suspend fun getFolders(scriptUrl: String): List<DriveFolder> {
        val separator = if (scriptUrl.contains("?")) "&" else "?"
        val fullUrl = "${scriptUrl.trim()}${separator}action=folders"
        val json = fetchWithRetry(fullUrl)
        val response = gson.fromJson(json, FoldersResponse::class.java)
        if (response.status != "ok") throw Exception("Ошибка ответа скрипта")
        return response.folders ?: emptyList()
    }

    suspend fun getFiles(scriptUrl: String, folderId: String): FilesResponse {
        val separator = if (scriptUrl.contains("?")) "&" else "?"
        val encodedId = URLEncoder.encode(folderId, "UTF-8")
        val fullUrl = "${scriptUrl.trim()}${separator}action=files&folderId=$encodedId"
        val json = fetchWithRetry(fullUrl)
        val response = gson.fromJson(json, FilesResponse::class.java)
        if (response.status != "ok") throw Exception("Ошибка получения треков")
        return response
    }
}
