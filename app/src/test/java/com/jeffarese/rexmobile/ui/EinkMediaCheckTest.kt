package com.jeffarese.rexmobile.ui

import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.net.SocketTimeoutException

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class EinkMediaCheckTest {
    private val host = "http://192.168.10.10:7297"
    private val id = "a".repeat(32)
    private val base = "http://192.168.10.10:18790"
    private val clip = RecentMediaItem(id, "test.mp4", "", "video", "$base/preview/$id")
    private fun fake(code: Int, text: String, stream: Boolean = false, range: String = "bytes 0-0/20") =
        OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            if (stream) {
                assertEquals(clip.fullUrl, request.url.toString())
                assertEquals("bytes=0-0", request.header("Range"))
            } else assertEquals("$base/recent", request.url.toString())
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(code).message("test")
                .header("Content-Type", if (stream) "video/mp4" else "application/json")
                .header("Content-Range", range).body(text.toResponseBody()).build()
        }.build()

    @Test fun distinguishesEmptyOfflineDeniedAndMalformed() = runBlocking {
        assertEquals(RecentCheck(), checkRecent(host, fake(200, "[]")))
        assertTrue(checkRecent(host, fake(403, "")).error!!.contains("403"))
        assertTrue(checkRecent(host, fake(200, "oops")).error!!.contains("格式"))
        val slow = OkHttpClient.Builder().addInterceptor { throw SocketTimeoutException() }.build()
        assertTrue(checkRecent(host, slow).error!!.contains("逾時"))
    }

    @Test fun onlySameHostRegisteredPathsAreAccepted() = runBlocking {
        val body = """[{"id":"$id","name":"test.mp4","type":"video","url":"/preview/$id"},
            {"id":"$id","name":"other.mp4","url":"https://example.org/preview/$id"}]"""
        assertEquals(listOf(clip), checkRecent(host, fake(200, body)).items)
    }

    @Test fun requireOneByteAndValidPartialResponse() = runBlocking {
        assertTrue(checkStream(clip, fake(206, "a", true)).contains("正常"))
        assertTrue(checkStream(clip, fake(200, "a", true)).contains("不受支援"))
        assertTrue(checkStream(clip, fake(206, "a", true, "bytes 1-1/20")).contains("不受支援"))
        assertTrue(checkStream(clip, fake(206, "", true)).contains("沒有回傳資料"))
        assertTrue(checkStream(clip, fake(403, "", true)).contains("403"))
    }
}
