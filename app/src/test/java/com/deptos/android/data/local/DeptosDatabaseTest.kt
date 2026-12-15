package com.deptos.android.data.local

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.deptos.android.domain.model.RealmRole
import com.deptos.android.testing.TestData
import com.deptos.android.testing.ownerUser
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DeptosDatabaseTest {
    private lateinit var database: DeptosDatabase

    @Before
    fun setUp() {
        val context: Context = ApplicationProvider.getApplicationContext()
        database = Room.inMemoryDatabaseBuilder(context, DeptosDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun `cachea la organizacion y la limpia`() = runTest {
        val entity = RealmEntity(
            id = 10,
            name = TestData.realmName,
            currency = "PYG",
            payloadJson = """{"id":10,"name":"${TestData.realmName}"}""",
            updatedAt = 1L,
        )

        database.realmDao().upsert(entity)

        assertEquals(TestData.realmName, database.realmDao().observe().first()?.name)
        assertEquals("PYG", database.realmDao().byId(10)?.currency)

        database.realmDao().upsert(entity.copy(name = "Renombrada", updatedAt = 2L))
        assertEquals(1, database.realmDao().all().size)
        assertEquals("Renombrada", database.realmDao().byId(10)?.name)

        database.realmDao().clear()
        assertNull(database.realmDao().observe().first())
    }

    @Test
    fun `guarda la sesion local con rol y realm`() = runTest {
        val user = ownerUser(id = 1, realmId = 10)

        database.userSessionDao().upsert(
            UserSessionEntity(
                id = user.id,
                email = user.email,
                firstname = user.firstname,
                lastname = user.lastname,
                realmId = user.realmId,
                role = user.role.wire,
                cachedAt = 1L,
            ),
        )

        val stored = database.userSessionDao().get()
        assertEquals(user.email, stored?.email)
        assertEquals(RealmRole.OWNER.wire, stored?.role)
        assertEquals(10, stored?.realmId)

        database.userSessionDao().clear()
        assertNull(database.userSessionDao().get())
    }

    @Test
    fun `RoomSessionLocalStore cachea y borra los datos locales`() = runTest {
        val store = RoomSessionLocalStore(database)
        val user = ownerUser(id = 1, realmId = 10)
        val realm = RealmEntity(
            id = 10,
            name = TestData.realmName,
            currency = "PYG",
            payloadJson = """{"id":10}""",
            updatedAt = 1L,
        )

        store.cacheUser(user)
        database.realmDao().upsert(realm)
        assertEquals(user.email, database.userSessionDao().get()?.email)
        assertEquals(TestData.realmName, database.realmDao().byId(10)?.name)

        store.clearLocalData()
        assertNull(database.userSessionDao().get())
        assertNull(database.realmDao().byId(10))
        assertNull(database.realmDao().observe().first())
    }
}
