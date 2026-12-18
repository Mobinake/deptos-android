package com.deptos.android.core.i18n

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import com.deptos.android.core.datastore.settingsDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.IOException
import java.util.Locale
import javax.inject.Inject
import javax.inject.Qualifier
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

enum class AppLanguage(val tag: String) {
    SPANISH("es"),
    PORTUGUESE("pt-BR"),
    ;

    val locale: Locale
        get() = Locale.forLanguageTag(tag)

    companion object {
        val default: AppLanguage = SPANISH

        fun fromTag(tag: String?): AppLanguage =
            entries.firstOrNull { it.tag.equals(tag, ignoreCase = true) } ?: default
    }
}

@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class SettingsDataStore

interface LanguageStorage {
    val language: Flow<AppLanguage>

    suspend fun read(): AppLanguage

    suspend fun write(language: AppLanguage)
}

@Singleton
class LanguageStore @Inject constructor(
    @param:SettingsDataStore private val dataStore: DataStore<Preferences>,
) : LanguageStorage {
    private companion object {
        val LANGUAGE_KEY = stringPreferencesKey("language")
    }

    override val language: Flow<AppLanguage> =
        dataStore.data
            .catch { error ->
                if (error is IOException) emit(emptyPreferences()) else throw error
            }
            .map { preferences -> AppLanguage.fromTag(preferences[LANGUAGE_KEY]) }

    override suspend fun read(): AppLanguage = language.first()

    override suspend fun write(language: AppLanguage) {
        dataStore.edit { preferences -> preferences[LANGUAGE_KEY] = language.tag }
    }
}
