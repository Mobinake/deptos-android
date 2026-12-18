package com.deptos.android.data.repository

import com.deptos.android.data.remote.dto.DeleteCheckDto
import com.deptos.android.data.remote.dto.DuplicateMatchDto
import com.deptos.android.data.remote.dto.DuplicateWarningDto
import com.deptos.android.domain.model.DeleteCheck
import com.deptos.android.domain.model.DuplicateMatch
import com.deptos.android.domain.model.DuplicateWarning

internal fun DeleteCheckDto.toDomain(): DeleteCheck = DeleteCheck(
    resource = resource,
    id = id,
    name = name,
    blocked = blocked,
    reason = reason,
    counts = counts,
)

internal fun DuplicateWarningDto.toDomain(): DuplicateWarning = DuplicateWarning(
    fields = fields,
    matches = matches.map { it.toDomain() },
    message = message,
)

internal fun DuplicateMatchDto.toDomain(): DuplicateMatch = DuplicateMatch(
    id = id,
    name = name,
    taxId = taxId,
)
