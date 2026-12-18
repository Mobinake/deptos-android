package com.deptos.android.core.i18n

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStoreFile
import androidx.test.core.app.ApplicationProvider
import java.io.File
import java.io.IOException
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class LanguageStoreTest {
    private fun <T> withStore(block: suspend (LanguageStore, DataStore<Preferences>, File) -> T): T = runBlocking {
        val context: Context = ApplicationProvider.getApplicationContext()
        val file = context.preferencesDataStoreFile("deptos_language_${UUID.randomUUID()}")
        val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
        val dataStore = PreferenceDataStoreFactory.create(
            scope = scope,
            produceFile = { file },
        )
        try {
            block(LanguageStore(dataStore), dataStore, file)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `sin valor guardado usa espanol por defecto`() = withStore { store, _, _ ->
        assertEquals(AppLanguage.SPANISH, store.read())
        assertEquals(AppLanguage.SPANISH, store.language.first())
    }

    @Test
    fun `persiste portugues en DataStore y lo recupera`() = withStore { store, _, file ->
        store.write(AppLanguage.PORTUGUESE)

        assertEquals(AppLanguage.PORTUGUESE, store.read())
        assertEquals(AppLanguage.PORTUGUESE, store.language.first())
        assertTrue("DataStore debe existir en disco", file.exists())
    }

    @Test
    fun `vuelve a espanol despues de portugues`() = withStore { store, _, _ ->
        store.write(AppLanguage.PORTUGUESE)
        store.write(AppLanguage.SPANISH)

        assertEquals(AppLanguage.SPANISH, store.read())
        assertEquals(AppLanguage.SPANISH, store.language.first())
    }

    @Test
    fun `un tag almacenado desconocido cae en espanol`() = withStore { store, dataStore, _ ->
        dataStore.edit { preferences -> preferences[stringPreferencesKey("language")] = "fr-FR" }

        assertEquals(AppLanguage.SPANISH, store.read())
        assertEquals(AppLanguage.SPANISH, store.language.first())
    }

    @Test
    fun `normaliza el tag portugues sin distinguir mayusculas`() {
        assertEquals(AppLanguage.SPANISH, AppLanguage.fromTag("fr-FR"))
        assertEquals(AppLanguage.SPANISH, AppLanguage.fromTag(null))
        assertEquals(AppLanguage.SPANISH, AppLanguage.fromTag("es"))
        assertEquals(AppLanguage.PORTUGUESE, AppLanguage.fromTag("pt-BR"))
        assertEquals(AppLanguage.PORTUGUESE, AppLanguage.fromTag("PT-BR"))
    }

    @Test
    fun `error de lectura de DataStore cae en espanol sin escribir`() = runBlocking {
        val store = LanguageStore(FailingDataStore(IOException("disco ilegible")))

        assertEquals(AppLanguage.SPANISH, store.read())
        assertEquals(AppLanguage.SPANISH, store.language.first())
    }

    @Test
    fun `error que no es IOException se propaga`() = runBlocking {
        val store = LanguageStore(FailingDataStore(IllegalStateException("corrupcion")))

        val failure = runCatching { store.read() }.exceptionOrNull()

        assertTrue(failure is IllegalStateException)
    }
}

private class FailingDataStore(
    private val failure: Throwable,
) : DataStore<Preferences> {
    override val data: Flow<Preferences> = flow { throw failure }

    override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences =
        throw failure
}
