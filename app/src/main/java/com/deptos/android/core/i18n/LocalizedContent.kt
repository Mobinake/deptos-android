package com.deptos.android.core.i18n

import android.content.Context
import android.content.ContextWrapper
import android.content.res.AssetManager
import android.content.res.Configuration
import android.content.res.Resources
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources

@Composable
fun LocalizedContent(language: AppLanguage, content: @Composable () -> Unit) {
    val baseConfiguration = LocalConfiguration.current
    val context = LocalContext.current
    val configuration = remember(language, baseConfiguration) {
        Configuration(baseConfiguration).apply {
            setLocale(language.locale)
        }
    }
    // why: createConfigurationContext devuelve ContextImpl sin Activity en su cadena; ContextWrapper preserva ComponentActivity para HiltViewModelFactory — #88
    val localizedContext = remember(context, configuration) {
        LocalizedContextWrapper(
            base = context,
            localizedResources = context.createConfigurationContext(configuration).resources,
        )
    }
    CompositionLocalProvider(
        LocalConfiguration provides configuration,
        LocalResources provides localizedContext.resources,
        LocalContext provides localizedContext,
        content = content,
    )
}

private class LocalizedContextWrapper(
    base: Context,
    private val localizedResources: Resources,
) : ContextWrapper(base) {
    override fun getResources(): Resources = localizedResources

    override fun getAssets(): AssetManager = localizedResources.assets
}
