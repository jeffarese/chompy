package com.jeffarese.rexmobile.ui

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONException
import java.io.InterruptedIOException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.util.concurrent.TimeUnit

// Probe only the existing private endpoint. No relay, redirects or periodic background traffic.
private val checkHttp by lazy {
    OkHttpClient.Builder().connectTimeout(4, TimeUnit.SECONDS).callTimeout(6, TimeUnit.SECONDS)
        .followRedirects(false).build()
}

internal fun mediaProblem(code: Int): String = when (code) {
    401, 403 -> "預覽服務拒絕存取（$code）。請確認手機或路由器的內網來源位址。"
    404, 410 -> "找不到預覽（$code）。請重新整理清單或更新連結。"
    416 -> "檔案不支援這段讀取。請確認檔案已完整寫入。"
    in 300..399 -> "預覽入口要求轉址，請確認連上正確的內網。"
    else -> "預覽服務回應異常（HTTP $code）。請檢查 Mac 的預覽服務。"
}

internal fun mediaProblem(error: Exception): String = when (error) {
    is CancellationException -> throw error
    is InterruptedIOException -> "連線逾時。請檢查 Wi-Fi 或 WireGuard，再重試。"
    is ConnectException, is NoRouteToHostException -> "連不到預覽服務。請檢查內網路由及 Mac 的 18790 連接埠。"
    is JSONException -> "媒體清單格式不符，請確認 Mac 的預覽服務。"
    else -> "讀取中斷，請檢查內網後重試。"
}

internal data class RecentCheck(val items: List<RecentMediaItem> = emptyList(), val error: String? = null)

internal fun parseRecent(body: String, base: String): List<RecentMediaItem> {
    val arr = JSONArray(body)
    return buildList {
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val id = o.optString("id")
            val name = o.optString("name")
            val path = o.optString("url")
            if (name.isNotBlank() && path == "/preview/$id" && PREVIEW_URL_IN_LINE.matches(base + path)) {
                add(RecentMediaItem(id, name, o.optString("folder"), o.optString("type", "image"), base + path))
            }
        }
        if (isEmpty() && arr.length() > 0) throw JSONException("Invalid media list")
    }
}

internal suspend fun checkRecent(hostUrl: String?, client: OkHttpClient = checkHttp): RecentCheck = withContext(Dispatchers.IO) {
    val base = "http://${lanMediaHost(hostUrl)}:18790"
    try {
        val req = Request.Builder().url("$base/recent").build()
        client.newCall(req).execute().use { response ->
            if (response.code != 200) RecentCheck(error = mediaProblem(response.code))
            else RecentCheck(parseRecent(response.body?.string().orEmpty(), base))
        }
    } catch (e: Exception) {
        RecentCheck(error = mediaProblem(e))
    }
}

internal suspend fun fetchRecentMedia(hostUrl: String?) = checkRecent(hostUrl).items

/** The list may work while the player cannot seek. Read exactly one byte of one registered clip. */
internal suspend fun checkStream(item: RecentMediaItem, client: OkHttpClient = checkHttp): String =
    withContext(Dispatchers.IO) {
        try {
            val req = Request.Builder().url(item.fullUrl).header("Range", "bytes=0-0").build()
            client.newCall(req).execute().use { response ->
                val type = response.header("Content-Type").orEmpty()
                val range = response.header("Content-Range").orEmpty()
                when {
                    response.code !in 200..299 -> mediaProblem(response.code)
                    response.code != 206 || !Regex("bytes 0-0/[1-9][0-9]*").matches(range) ->
                        "清單正常，影音分段讀取不受支援。"
                    !type.startsWith("video/") && !type.startsWith("audio/") ->
                        "清單正常，測試檔案沒有回傳影音格式。"
                    response.body?.byteStream()?.read() !in 0..255 -> "測試檔案沒有回傳資料。"
                    else -> "已連線 · 影音分段讀取正常"
                }
            }
        } catch (e: Exception) {
            mediaProblem(e)
        }
    }
