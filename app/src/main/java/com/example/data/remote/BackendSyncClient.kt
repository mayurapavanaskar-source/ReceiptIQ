package com.example.data.remote

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.TimeUnit

data class BackendHealthResult(
    val reachable: Boolean,
    val message: String,
    val ocrInfo: String? = null
)

/**
 * Optional client for users hosting the optimized ReceiptIQ FastAPI backend.
 * URL is strictly user-configured at runtime (no hardcoded local or tunnel URLs).
 */
class BackendSyncClient {

    private val client = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build()

    suspend fun checkHealth(baseUrl: String): BackendHealthResult = withContext(Dispatchers.IO) {
        val clean = baseUrl.trim().trimEnd('/')
        if (!clean.startsWith("http://") && !clean.startsWith("https://")) {
            return@withContext BackendHealthResult(
                reachable = false,
                message = "URL must start with https:// or http://"
            )
        }
        try {
            val req = Request.Builder()
                .url("$clean/health")
                .get()
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    return@withContext BackendHealthResult(
                        reachable = false,
                        message = "Backend responded with HTTP ${resp.code}"
                    )
                }
                val body = resp.body?.string().orEmpty()
                val json = try { JSONObject(body) } catch (_: Exception) { null }
                val status = json?.optString("status", "ok") ?: "ok"
                BackendHealthResult(
                    reachable = true,
                    message = "Connected to ReceiptIQ API (status: $status)",
                    ocrInfo = json?.optString("ocr_engine", "")?.ifBlank { null }
                )
            }
        } catch (e: Exception) {
            BackendHealthResult(
                reachable = false,
                message = e.message ?: "Unable to reach backend server"
            )
        }
    }
}
