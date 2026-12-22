package com.deptos.android.ui

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.dp
import com.deptos.android.R
import com.deptos.android.domain.model.SyncStatus
import com.deptos.android.ui.theme.DeptosTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SyncStatusUiTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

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

    @Test
    fun `SyncStatusBadge mantiene area tactil minima de 48dp`() {
        composeRule.setContent {
            DeptosTheme(darkTheme = false) {
                SyncStatusBadge(status = SyncStatus.PENDING_UPDATE)
            }
        }
        val label = composeRule.activity.getString(R.string.sync_pending_update)
        composeRule.onNodeWithText(label, useUnmergedTree = false)
            .assertHasClickAction()
            .assertHeightIsAtLeast(48.dp)
    }
}
