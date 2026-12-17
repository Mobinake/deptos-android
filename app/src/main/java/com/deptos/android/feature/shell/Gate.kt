package com.deptos.android.feature.shell

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.deptos.android.core.datastore.OnboardingStorage
import com.deptos.android.core.session.AuthGateway
import com.deptos.android.core.session.SessionState
import com.deptos.android.domain.model.UserAccount
import com.deptos.android.domain.repository.RealmRepository
import com.deptos.android.feature.organization.OnboardingScreen
import com.deptos.android.ui.LoadingScreen
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class GateUiState(
    val loading: Boolean = true,
    val needsOnboarding: Boolean = false,
)

@HiltViewModel
class GateViewModel @Inject constructor(
    private val auth: AuthGateway,
    private val onboardingStorage: OnboardingStorage,
    private val realmRepository: RealmRepository,
) : ViewModel() {
    private val user: UserAccount? = (auth.state.value as? SessionState.LoggedIn)?.user
    private val _state = MutableStateFlow(GateUiState())
    val state: StateFlow<GateUiState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            val current = user
            if (current == null || !current.isOwner) {
                _state.value = GateUiState(loading = false, needsOnboarding = false)
                return@launch
            }
            val completedRealm = onboardingStorage.completedRealmId.first()
            if (completedRealm == current.realmId) {
                _state.value = GateUiState(loading = false, needsOnboarding = false)
                return@launch
            }
            if (hasConfiguredServerData()) {
                onboardingStorage.markCompleted(current.realmId)
                _state.value = GateUiState(loading = false, needsOnboarding = false)
            } else {
                _state.value = GateUiState(loading = false, needsOnboarding = true)
            }
        }
    }

    private suspend fun hasConfiguredServerData(): Boolean {
        val fresh = realmRepository.refresh().getOrNull()
        if (fresh != null) return fresh.hasConfiguredData
        return realmRepository.observe().first()?.hasConfiguredData == true
    }

    fun complete() {
        val current = user ?: return
        viewModelScope.launch {
            onboardingStorage.markCompleted(current.realmId)
            _state.update { it.copy(needsOnboarding = false) }
        }
    }
}

@Composable
fun AppGate(user: UserAccount, viewModel: GateViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    when {
        state.loading -> LoadingScreen()
        state.needsOnboarding -> OnboardingScreen(onCompleted = viewModel::complete)
        else -> MainShell(user)
    }
}
