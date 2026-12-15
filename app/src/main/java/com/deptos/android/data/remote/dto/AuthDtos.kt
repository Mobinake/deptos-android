package com.deptos.android.data.remote.dto

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class LoginRequestDto(val email: String, val password: String)

@Serializable
data class SignupStatusDto(val open: Boolean = false)

@Serializable
data class SignupRequestDto(
    val email: String,
    val password: String,
    val firstname: String,
    val lastname: String,
    val name: String? = null,
)

@Serializable
data class RefreshRequestDto(@SerialName("refresh_token") val refreshToken: String)

@Serializable
data class ChangePasswordRequestDto(
    @SerialName("current_password") val currentPassword: String,
    @SerialName("new_password") val newPassword: String,
)

@Serializable
data class MeDto(
    val id: Int,
    val email: String = "",
    val firstname: String = "",
    val lastname: String = "",
    @SerialName("realm_id") val realmId: Int = 0,
    val role: String = "owner",
    val permissions: List<String> = emptyList(),
)

@Serializable
data class TokenResponseDto(
    @SerialName("access_token") val accessToken: String,
    @SerialName("refresh_token") val refreshToken: String,
    @SerialName("expires_in") val expiresIn: Int = 0,
    val user: MeDto? = null,
)

@Serializable
data class ErrorEnvelopeDto(val error: ErrorBodyDto? = null)

@Serializable
data class ErrorBodyDto(
    val code: String = "",
    val message: String = "",
    val details: kotlinx.serialization.json.JsonElement? = null,
)
