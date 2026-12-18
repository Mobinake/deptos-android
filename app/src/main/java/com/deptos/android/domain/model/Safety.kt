package com.deptos.android.domain.model

data class DeleteCheck(
    val resource: String,
    val id: Int,
    val name: String,
    val blocked: Boolean,
    val reason: String? = null,
    val counts: Map<String, Int> = emptyMap(),
)

data class DuplicateMatch(
    val id: Int,
    val name: String,
    val taxId: String? = null,
)

data class DuplicateWarning(
    val fields: List<String> = emptyList(),
    val matches: List<DuplicateMatch> = emptyList(),
    val message: String = "",
)
