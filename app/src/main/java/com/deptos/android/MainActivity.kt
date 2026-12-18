package com.deptos.android

import android.content.Context
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.deptos.android.core.i18n.AppLanguage
import com.deptos.android.core.i18n.LanguageStorage
import com.deptos.android.core.i18n.LocalizedContent
import com.deptos.android.core.session.SessionState
import com.deptos.android.feature.auth.AuthFlow
import com.deptos.android.feature.shell.AppGate
import com.deptos.android.ui.LoadingScreen
import com.deptos.android.ui.SessionViewModel
import com.deptos.android.ui.theme.DeptosTheme
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    @Inject
    lateinit var languageStore: LanguageStorage

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val language by languageStore.language.collectAsStateWithLifecycle(
                initialValue = AppLanguage.default,
            )
            LocalizedContent(language) {
                DeptosTheme {
                    Surface(modifier = Modifier.fillMaxSize()) {
                        DeptosRoot()
                    }
                }
            }
        }
    }
}

@Composable
private fun DeptosRoot(viewModel: SessionViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    when (val session = state) {
        is SessionState.Loading -> LoadingScreen()
        is SessionState.LoggedOut -> AuthFlow()
        is SessionState.LoggedIn -> AppGate(session.user)
    }
}
