package com.deptos.android.core.network

import java.util.concurrent.atomic.AtomicReference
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

data class SessionSnapshot(
    val sessionId: Long,
    val accessToken: String?,
    val refreshToken: String?,
)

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

    private val state = AtomicReference(SessionSnapshot(0L, accessToken = null, refreshToken = null))

    private val _session = MutableStateFlow(0L)
    val session: StateFlow<Long> = _session.asStateFlow()

    val snapshot: SessionSnapshot get() = state.get()
    val accessToken: String? get() = snapshot.accessToken
    val refreshToken: String? get() = snapshot.refreshToken
    val sessionId: Long get() = snapshot.sessionId

    fun set(access: String?, refresh: String?) {
        state.updateAndGet { current -> current.copy(accessToken = access, refreshToken = refresh) }
    }

    @Synchronized
    fun advanceSession(): Long = publishSession { current ->
        SessionSnapshot(current.sessionId + 1, accessToken = null, refreshToken = null)
    }

    @Synchronized
    fun beginSession(access: String, refresh: String): Long = publishSession { current ->
        SessionSnapshot(current.sessionId + 1, accessToken = access, refreshToken = refresh)
    }

    private fun publishSession(transform: (SessionSnapshot) -> SessionSnapshot): Long {
        val next = state.updateAndGet(transform)
        _session.value = next.sessionId
        return next.sessionId
    }

    fun clear() = set(null, null)
}

@Singleton
class AuthInterceptor @Inject constructor(private val tokens: SessionTokens) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val snapshot = tokens.snapshot
        val builder = chain.request().newBuilder()
            .tag(SessionRequestTag::class.java, SessionRequestTag(snapshot.sessionId))
        if (!snapshot.accessToken.isNullOrBlank()) {
            builder.header("Authorization", "Bearer ${snapshot.accessToken}")
        }
        return chain.proceed(builder.build())
    }
}
