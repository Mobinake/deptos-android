package com.deptos.android.domain

import com.deptos.android.domain.model.Permissions
import com.deptos.android.domain.model.RealmRole
import com.deptos.android.domain.model.UserAccount
import com.deptos.android.domain.navigation.NavSection
import com.deptos.android.domain.navigation.startSection
import com.deptos.android.domain.navigation.visibleSections
import com.deptos.android.feature.shell.LeasesRoute
import com.deptos.android.feature.shell.PropertiesRoute
import com.deptos.android.feature.shell.RentsRoute
import com.deptos.android.feature.shell.TenantsRoute
import com.deptos.android.testing.collaboratorUser
import com.deptos.android.testing.ownerUser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NavSectionTest {
    @Test
    fun `el owner ve todas las secciones`() {
        val sections = visibleSections(ownerUser())

        assertEquals(NavSection.entries.toList(), sections)
    }

    @Test
    fun `el colaborador no ve organizacion ni acceso`() {
        val sections = visibleSections(collaboratorUser())

        assertFalse(sections.contains(NavSection.ORGANIZATION))
        assertFalse(sections.contains(NavSection.ACCESS))
        assertTrue(sections.contains(NavSection.PROPERTIES))
        assertTrue(sections.contains(NavSection.LEASES))
        assertTrue(sections.contains(NavSection.TENANTS))
        assertTrue(sections.contains(NavSection.SETTINGS))
    }

    @Test
    fun `propiedades requiere el permiso de lectura`() {
        val user = UserAccount(
            id = 3,
            email = "sin-permisos@deptos.test",
            role = RealmRole.COLLABORATOR,
            permissions = setOf(Permissions.LEASE_VIEW),
        )

        assertFalse(NavSection.PROPERTIES.isVisibleFor(user))
        assertTrue(NavSection.LEASES.isVisibleFor(user))
    }

    @Test
    fun `ajustes esta siempre visible para una sesion valida`() {
        val user = UserAccount(id = 4, email = "solo-ajustes@deptos.test", role = RealmRole.COLLABORATOR)

        assertEquals(listOf(NavSection.SETTINGS), visibleSections(user))
    }

    @Test
    fun `inquilinos requiere el permiso tenant_view`() {
        val user = UserAccount(
            id = 5,
            email = "inquilinos@deptos.test",
            role = RealmRole.COLLABORATOR,
            permissions = setOf(Permissions.PROPERTY_VIEW),
        )

        assertFalse(NavSection.TENANTS.isVisibleFor(user))
        assertTrue(NavSection.TENANTS.isVisibleFor(collaboratorUser()))
    }

    @Test
    fun `sin sesion no hay secciones`() {
        assertTrue(visibleSections(null).isEmpty())
    }

    @Test
    fun `organizacion y acceso exigen permisos de gestion`() {
        val soloLectura = collaboratorUser()

        assertFalse(NavSection.ORGANIZATION.isVisibleFor(soloLectura))
        assertFalse(NavSection.ACCESS.isVisibleFor(soloLectura))
        assertTrue(soloLectura.hasPermission(Permissions.REALM_VIEW))
    }

    @Test
    fun `dashboard requiere dashboard_view y busqueda requiere realm_view`() {
        val conDashboard = UserAccount(
            id = 6,
            email = "dashboard@deptos.test",
            role = RealmRole.COLLABORATOR,
            permissions = setOf(Permissions.DASHBOARD_VIEW),
        )
        val conRealmView = UserAccount(
            id = 7,
            email = "busqueda@deptos.test",
            role = RealmRole.COLLABORATOR,
            permissions = setOf(Permissions.REALM_VIEW),
        )

        assertTrue(NavSection.DASHBOARD.isVisibleFor(conDashboard))
        assertFalse(NavSection.SEARCH.isVisibleFor(conDashboard))
        assertTrue(NavSection.SEARCH.isVisibleFor(conRealmView))
        assertFalse(NavSection.DASHBOARD.isVisibleFor(conRealmView))
        assertTrue(NavSection.DASHBOARD.isVisibleFor(collaboratorUser()))
    }

    @Test
    fun `la ruta de inquilinos transporta el local id opcional`() {
        val route = TenantsRoute(openLocalId = "local-21")

        assertEquals("local-21", route.openLocalId)
        assertNull(TenantsRoute().openLocalId)
        assertEquals(TenantsRoute(), TenantsRoute(openLocalId = null))
    }

    @Test
    fun `alquileres requiere el permiso rent_view y RentsRoute transporta parametros opcionales`() {
        val sinPermiso = UserAccount(
            id = 8,
            email = "sin-rent@deptos.test",
            role = RealmRole.COLLABORATOR,
            permissions = setOf(Permissions.TENANT_VIEW),
        )
        assertFalse(NavSection.RENTS.isVisibleFor(sinPermiso))
        assertTrue(NavSection.RENTS.isVisibleFor(collaboratorUser()))

        val route = RentsRoute(tenantId = 21, term = 2026120100L)
        assertEquals(21, route.tenantId)
        assertEquals(2026120100L, route.term)
        assertNull(RentsRoute().tenantId)
    }

    @Test
    fun `las rutas de detalle transportan local id y server id opcionales`() {
        val property = PropertiesRoute(openLocalId = "p1", openServerId = 5)
        val lease = LeasesRoute(openLocalId = "l1", openServerId = 3)
        val tenant = TenantsRoute(openLocalId = "t1", openServerId = 21)

        assertEquals("p1", property.openLocalId)
        assertEquals(5, property.openServerId)
        assertEquals("l1", lease.openLocalId)
        assertEquals(3, lease.openServerId)
        assertEquals("t1", tenant.openLocalId)
        assertEquals(21, tenant.openServerId)
        assertNull(PropertiesRoute().openLocalId)
        assertNull(LeasesRoute().openServerId)
        assertNull(TenantsRoute().openServerId)
    }

    @Test
    fun `el inicio prioriza dashboard y luego alquileres`() {
        assertEquals(NavSection.DASHBOARD, startSection(ownerUser()))
        assertEquals(NavSection.DASHBOARD, startSection(collaboratorUser()))

        val soloAlquileres = UserAccount(
            id = 9,
            email = "alquileres@deptos.test",
            role = RealmRole.COLLABORATOR,
            permissions = setOf(Permissions.RENT_VIEW),
        )
        val soloPropiedades = UserAccount(
            id = 10,
            email = "propiedades@deptos.test",
            role = RealmRole.COLLABORATOR,
            permissions = setOf(Permissions.PROPERTY_VIEW),
        )
        val sinPermisos = UserAccount(id = 11, email = "ajustes@deptos.test", role = RealmRole.COLLABORATOR)

        assertEquals(NavSection.RENTS, startSection(soloAlquileres))
        assertEquals(NavSection.PROPERTIES, startSection(soloPropiedades))
        assertEquals(NavSection.SETTINGS, startSection(sinPermisos))
    }

    @Test
    fun `solo organizacion acceso y ajustes son administracion`() {
        val admin = NavSection.entries.filter { it.isAdministration }

        assertEquals(listOf(NavSection.ORGANIZATION, NavSection.ACCESS, NavSection.SETTINGS), admin)
    }
}
