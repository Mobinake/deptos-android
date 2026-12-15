package com.deptos.android.core.network

import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BaseUrlInterceptorTest {
    private fun capture(endpoint: ApiEndpoint, url: String): okhttp3.Request {
        val interceptor = BaseUrlInterceptor(endpoint)
        var captured: Request? = null
        val client = OkHttpClient.Builder()
            .addInterceptor(interceptor)
            .addInterceptor { chain ->
                captured = chain.request()
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .build()
            }
            .build()
        client.newCall(Request.Builder().url(url).build()).execute().use { }
        return captured!!
    }

    @Test
    fun `aplica el path base preservando query`() {
        val endpoint = ApiEndpoint()
        assertTrue(endpoint.override("https://example.test/mobile/"))

        val request = capture(endpoint, "http://original.test/api/v1/properties?limit=200&updated_since=2026-12-01")

        assertEquals("https", request.url.scheme)
        assertEquals("example.test", request.url.host)
        assertEquals("/mobile/api/v1/properties", request.url.encodedPath)
        assertEquals("limit=200&updated_since=2026-12-01", request.url.encodedQuery)
    }

    @Test
    fun `no duplica el prefijo del base url`() {
        val endpoint = ApiEndpoint()
        assertTrue(endpoint.override("https://example.test/mobile/"))

        val request = capture(endpoint, "https://example.test/mobile/api/v1/realm?x=1")

        assertEquals("/mobile/api/v1/realm", request.url.encodedPath)
        assertEquals("x=1", request.url.encodedQuery)
    }

    @Test
    fun `root only sigue funcionando`() {
        val endpoint = ApiEndpoint()
        assertTrue(endpoint.override("https://example.test/"))

        val request = capture(endpoint, "http://original.test/api/v1/auth/me?x=2")

        assertEquals("/api/v1/auth/me", request.url.encodedPath)
        assertEquals("x=2", request.url.encodedQuery)
    }
}
