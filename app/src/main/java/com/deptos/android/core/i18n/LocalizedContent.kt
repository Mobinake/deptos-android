package com.deptos.android.core.i18n

import android.content.res.Configuration
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext

@Composable
fun LocalizedContent(language: AppLanguage, content: @Composable () -> Unit) {
    val baseConfiguration = LocalConfiguration.current
    val context = LocalContext.current
    val configuration = remember(language, baseConfiguration) {
        Configuration(baseConfiguration).apply {
            setLocale(language.locale)
        }
    }
    val localizedContext = remember(context, configuration) {
        context.createConfigurationContext(configuration)
    }
    CompositionLocalProvider(
        LocalConfiguration provides configuration,
        LocalContext provides localizedContext,
        content = content,
    )
}
