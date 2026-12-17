package com.deptos.android.ui

import com.deptos.android.R
import com.deptos.android.domain.model.SyncStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SyncStatusUiTest {
    @Test
    fun `un registro sincronizado no muestra chip`() {
        assertNull(syncStatusInfo(SyncStatus.SYNCED))
    }

    @Test
    fun `los pendientes explican que se enviaran al recuperar conexion`() {
        val create = syncStatusInfo(SyncStatus.PENDING_CREATE)
        val update = syncStatusInfo(SyncStatus.PENDING_UPDATE)

        assertEquals(R.string.sync_pending_create, create?.labelRes)
        assertEquals(R.string.sync_pending_create_explanation, create?.explanationRes)
        assertEquals(SyncStatusIcon.PENDING, create?.icon)
        assertFalse(create?.isConflict == true)

        assertEquals(R.string.sync_pending_update, update?.labelRes)
        assertEquals(R.string.sync_pending_update_explanation, update?.explanationRes)
        assertEquals(SyncStatusIcon.PENDING, update?.icon)
        assertFalse(update?.isConflict == true)
    }

    @Test
    fun `el conflicto se presenta como estado distinguible con acciones`() {
        val conflict = syncStatusInfo(SyncStatus.FAILED_CONFLICT)

        assertEquals(R.string.sync_failed_conflict, conflict?.labelRes)
        assertEquals(R.string.sync_failed_conflict_explanation, conflict?.explanationRes)
        assertEquals(SyncStatusIcon.CONFLICT, conflict?.icon)
        assertTrue(conflict?.isConflict == true)
    }
}
