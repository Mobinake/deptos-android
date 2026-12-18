package com.deptos.android.core.network

import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import okhttp3.HttpUrl
import okhttp3.Interceptor
import okhttp3.Response

data class SessionRequestTag(val sessionId: Long)

// why: cambiar de servidor en debug surte efecto sin recrear Retrofit ni OkHttp — #6
@Singleton
class BaseUrlInterceptor @Inject constructor(private val endpoint: ApiEndpoint) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val base = endpoint.baseUrl
        val original = chain.request()
        val rewritten = original.url.newBuilder()
            .scheme(base.scheme)
            .host(base.host)
            .port(base.port)
            .encodedPath(resolvePath(base, original.url.encodedPath))
            .build()
        return chain.proceed(original.newBuilder().url(rewritten).build())
    }

    private fun resolvePath(base: HttpUrl, requestPath: String): String {
        val prefix = base.encodedPath.trimEnd('/')
        if (prefix.isEmpty()) return requestPath
        if (requestPath == prefix || requestPath.startsWith("$prefix/")) return requestPath
        return prefix + (if (requestPath.startsWith("/")) requestPath else "/$requestPath")
    }
}

@Singleton
class SessionTokens @Inject constructor() {
    val mutex = Mutex()

    @Volatile
    var accessToken: String? = null

    @Volatile
    var refreshToken: String? = null

    private val _session = MutableStateFlow(0L)
    val session: StateFlow<Long> = _session.asStateFlow()

    @Volatile
    var sessionId: Long = 0L
        private set

    fun set(access: String?, refresh: String?) {
        accessToken = access
        refreshToken = refresh
    }

    @Synchronized
    fun advanceSession(): Long = nextSession()

    @Synchronized
    fun beginSession(access: String, refresh: String): Long {
        val next = nextSession()
        set(access, refresh)
        return next
    }

    private fun nextSession(): Long {
        val next = sessionId + 1
        sessionId = next
        _session.value = next
        return next
    }

    fun clear() = set(null, null)
}

@Singleton
class AuthInterceptor @Inject constructor(private val tokens: SessionTokens) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val token = tokens.accessToken
        val builder = chain.request().newBuilder()
            .tag(SessionRequestTag::class.java, SessionRequestTag(tokens.sessionId))
        if (!token.isNullOrBlank()) {
            builder.header("Authorization", "Bearer $token")
        }
        return chain.proceed(builder.build())
    }
}
