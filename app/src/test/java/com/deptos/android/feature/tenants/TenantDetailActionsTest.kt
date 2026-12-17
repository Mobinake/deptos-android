package com.deptos.android.feature.tenants

import com.deptos.android.domain.model.TenantStatus
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TenantDetailActionsTest {
    @Test
    fun `un contrato activo con conexion y servidor habilita todas las acciones`() {
        val actions = tenantDetailActions(
            canWrite = true,
            status = TenantStatus.ACTIVE,
            online = true,
            hasServerId = true,
            busy = false,
        )

        assertTrue(actions.canEdit)
        assertTrue(actions.canRenew)
        assertTrue(actions.canAddMovement)
        assertTrue(actions.canTerminate)
        assertTrue(actions.canDelete)
    }

    @Test
    fun `un contrato terminado bloquea editar renovar y agregar movimientos`() {
        val actions = tenantDetailActions(
            canWrite = true,
            status = TenantStatus.TERMINATED,
            online = true,
            hasServerId = true,
            busy = false,
        )

        assertFalse(actions.canEdit)
        assertFalse(actions.canRenew)
        assertFalse(actions.canAddMovement)
        assertFalse(actions.canTerminate)
        assertTrue(actions.canDelete)
    }

    @Test
    fun `sin conexion o sin servidor no se puede terminar pero si editar`() {
        val offline = tenantDetailActions(
            canWrite = true,
            status = TenantStatus.ACTIVE,
            online = false,
            hasServerId = true,
            busy = false,
        )
        val unsynced = tenantDetailActions(
            canWrite = true,
            status = TenantStatus.ACTIVE,
            online = true,
            hasServerId = false,
            busy = false,
        )

        assertTrue(offline.canEdit)
        assertFalse(offline.canTerminate)
        assertFalse(unsynced.canTerminate)
    }

    @Test
    fun `un colaborador sin permiso de escritura no tiene acciones`() {
        val actions = tenantDetailActions(
            canWrite = false,
            status = TenantStatus.ACTIVE,
            online = true,
            hasServerId = true,
            busy = false,
        )

        assertFalse(actions.canEdit)
        assertFalse(actions.canRenew)
        assertFalse(actions.canAddMovement)
        assertFalse(actions.canTerminate)
        assertFalse(actions.canDelete)
    }

    @Test
    fun `mientras hay una operacion en curso se bloquean las acciones`() {
        val actions = tenantDetailActions(
            canWrite = true,
            status = TenantStatus.ACTIVE,
            online = true,
            hasServerId = true,
            busy = true,
        )

        assertFalse(actions.canEdit)
        assertFalse(actions.canRenew)
        assertFalse(actions.canAddMovement)
        assertFalse(actions.canTerminate)
        assertFalse(actions.canDelete)
    }
}
