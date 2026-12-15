package com.deptos.android.di

import com.deptos.android.core.network.AuthInterceptor
import com.deptos.android.core.network.SessionTokens
import com.deptos.android.testing.TestData
import com.deptos.android.testing.jsonHeaders
import java.util.UUID
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.logging.HttpLoggingInterceptor
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class LoggingRedactionTest {
    private lateinit var server: MockWebServer

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
    }

    @After
    fun tearDown() {
        runCatching { server.close() }
    }

    @Test
    fun `el logging redacta el header Authorization`() {
        val token = "access-" + UUID.randomUUID()
        val tokens = SessionTokens().apply { set(token, TestData.refreshToken) }
        val logging = NetworkModule.provideLogging()
        assertEquals(HttpLoggingInterceptor.Level.HEADERS, logging.level)
        val records = mutableListOf<String>()
        val loggerField = HttpLoggingInterceptor::class.java.getDeclaredField("logger")
        loggerField.isAccessible = true
        loggerField.set(logging, HttpLoggingInterceptor.Logger { message -> records += message })
        val client = OkHttpClient.Builder()
            .addInterceptor(AuthInterceptor(tokens))
            .addInterceptor(logging)
            .build()
        server.enqueue(MockResponse(code = 200, headers = jsonHeaders(), body = "{}"))

        client.newCall(
            Request.Builder().url(server.url("/api/v1/realm")).build(),
        ).execute().use { response ->
            assertTrue(response.isSuccessful)
        }

        val output = records.joinToString("\n")
        assertTrue(output, output.contains("Authorization"))
        assertFalse(output, output.contains(token))
    }
}
