package com.deptos.android.core.network

import com.deptos.android.core.session.SessionStorage
import com.deptos.android.data.remote.DeptosApi
import com.deptos.android.data.remote.dto.RefreshRequestDto
import java.io.IOException
import javax.inject.Inject
import javax.inject.Named
import javax.inject.Singleton
import kotlinx.coroutines.runBlocking
import retrofit2.HttpException

@Singleton
class RetrofitTokenRefresher @Inject constructor(
    @param:Named("plain") private val plainApi: DeptosApi,
    private val tokens: SessionTokens,
    private val store: SessionStorage,
) : TokenRefresher {
    override fun refreshSync(refreshToken: String): RefreshOutcome = runBlocking {
        try {
            val response = plainApi.refresh(RefreshRequestDto(refreshToken))
            tokens.set(response.accessToken, response.refreshToken)
            store.updateTokens(response.accessToken, response.refreshToken)
            RefreshOutcome.REFRESHED
        } catch (error: HttpException) {
            when (error.code()) {
                400, 401, 403, 422 -> RefreshOutcome.REJECTED
                else -> RefreshOutcome.INCONCLUSIVE
            }
        } catch (error: IOException) {
            RefreshOutcome.INCONCLUSIVE
        } catch (error: Throwable) {
            RefreshOutcome.INCONCLUSIVE
        }
    }
}
