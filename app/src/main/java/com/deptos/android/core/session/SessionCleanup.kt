package com.deptos.android.core.session

import com.deptos.android.core.network.SessionTokens
import kotlinx.coroutines.CancellationException

internal suspend fun runPendingLocalCleanup(
    store: SessionStorage,
    cleaner: SessionLocalStore,
): Throwable? {
    val pending = try {
        store.isLocalDataCleanupPending()
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (error: Throwable) {
        return error
    }
    if (!pending) return null
    return try {
        cleaner.clearLocalData()
        store.clearLocalDataCleanupPending()
        null
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (error: Throwable) {
        error
    }
}

internal suspend fun signOutCleanup(
    tokens: SessionTokens,
    store: SessionStorage,
    cleaner: SessionLocalStore,
    signedOutSessionId: Long,
    clearLocalData: Boolean,
): List<Throwable> {
    val failures = mutableListOf<Throwable>()
    tokens.clear()
    try {
        store.markSignOutPending(signedOutSessionId)
    } catch (error: Throwable) {
        failures += error
    }
    val cleanupNeeded = clearLocalData || runCatching { store.isLocalDataCleanupPending() }.getOrDefault(false)
    if (cleanupNeeded) {
        try {
            cleaner.clearLocalData()
            try {
                store.clearLocalDataCleanupPending()
            } catch (error: Throwable) {
                failures += error
            }
        } catch (error: Throwable) {
            failures += error
            try {
                store.markLocalDataCleanupPending()
            } catch (markError: Throwable) {
                failures += markError
            }
        }
    }
    try {
        store.clearStored()
    } catch (error: Throwable) {
        failures += error
    }
    return failures
}
