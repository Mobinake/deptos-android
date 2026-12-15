package com.deptos.android.data.remote

import com.deptos.android.data.remote.dto.ChangePasswordRequestDto
import com.deptos.android.data.remote.dto.LoginRequestDto
import com.deptos.android.data.remote.dto.MeDto
import com.deptos.android.data.remote.dto.MemberCreateDto
import com.deptos.android.data.remote.dto.MemberDto
import com.deptos.android.data.remote.dto.RealmDto
import com.deptos.android.data.remote.dto.RealmUpdateDto
import com.deptos.android.data.remote.dto.RefreshRequestDto
import com.deptos.android.data.remote.dto.SignupRequestDto
import com.deptos.android.data.remote.dto.SignupStatusDto
import com.deptos.android.data.remote.dto.TokenResponseDto
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.PATCH
import retrofit2.http.POST
import retrofit2.http.Path

interface DeptosApi {
    @GET("api/v1/auth/signup/status")
    suspend fun signupStatus(): SignupStatusDto

    @POST("api/v1/auth/signup")
    suspend fun signup(@Body body: SignupRequestDto): TokenResponseDto

    @POST("api/v1/auth/login")
    suspend fun login(@Body body: LoginRequestDto): TokenResponseDto

    @POST("api/v1/auth/refresh")
    suspend fun refresh(@Body body: RefreshRequestDto): TokenResponseDto

    @POST("api/v1/auth/logout")
    suspend fun logout(@Body body: RefreshRequestDto)

    @POST("api/v1/auth/change-password")
    suspend fun changePassword(@Body body: ChangePasswordRequestDto)

    @GET("api/v1/auth/me")
    suspend fun me(): MeDto

    @GET("api/v1/realm")
    suspend fun realm(): RealmDto

    @PATCH("api/v1/realm")
    suspend fun updateRealm(@Body body: RealmUpdateDto): RealmDto

    @GET("api/v1/realm/members")
    suspend fun members(): List<MemberDto>

    @POST("api/v1/realm/members")
    suspend fun addMember(@Body body: MemberCreateDto): MemberDto

    @DELETE("api/v1/realm/members/{id}")
    suspend fun removeMember(@Path("id") id: Int)
}
