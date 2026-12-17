package com.deptos.android.feature.help

import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.deptos.android.R
import com.deptos.android.core.datastore.FirstStepsStorage
import com.deptos.android.domain.repository.LeaseRepository
import com.deptos.android.domain.repository.PropertyRepository
import com.deptos.android.domain.repository.RealmRepository
import com.deptos.android.domain.repository.RentRepository
import com.deptos.android.domain.repository.TenantRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.LocalDate
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class HelpStep(
    @param:StringRes val titleRes: Int,
    @param:StringRes val descriptionRes: Int,
) {
    ORGANIZATION(R.string.help_step_organization, R.string.help_step_organization_desc),
    LEASE_TEMPLATE(R.string.help_step_lease_template, R.string.help_step_lease_template_desc),
    PROPERTY(R.string.help_step_property, R.string.help_step_property_desc),
    TENANT(R.string.help_step_tenant, R.string.help_step_tenant_desc),
    RENTS(R.string.help_step_rents, R.string.help_step_rents_desc),
}

data class HelpStepState(
    val step: HelpStep,
    val completed: Boolean = false,
)

data class HelpUiState(
    val steps: List<HelpStepState> = HelpStep.entries.map { HelpStepState(it) },
    val loading: Boolean = true,
    val collapsed: Boolean = false,
) {
    val completedCount: Int get() = steps.count { it.completed }
    val totalCount: Int get() = steps.size
    val progress: Float
        get() = if (totalCount == 0) 0f else completedCount.toFloat() / totalCount
}

data class FirstStepsSnapshot(
    val hasOrganization: Boolean,
    val hasLeaseTemplate: Boolean,
    val hasProperty: Boolean,
    val hasTenant: Boolean,
    val hasRent: Boolean,
)

fun firstStepsProgress(snapshot: FirstStepsSnapshot): List<HelpStepState> = listOf(
    HelpStepState(HelpStep.ORGANIZATION, snapshot.hasOrganization),
    HelpStepState(HelpStep.LEASE_TEMPLATE, snapshot.hasLeaseTemplate),
    HelpStepState(HelpStep.PROPERTY, snapshot.hasProperty),
    HelpStepState(HelpStep.TENANT, snapshot.hasTenant),
    HelpStepState(HelpStep.RENTS, snapshot.hasRent),
)

@HiltViewModel
class HelpViewModel @Inject constructor(
    realmRepository: RealmRepository,
    leaseRepository: LeaseRepository,
    propertyRepository: PropertyRepository,
    tenantRepository: TenantRepository,
    rentRepository: RentRepository,
    private val firstStepsStorage: FirstStepsStorage,
) : ViewModel() {
    private val _uiState = MutableStateFlow(HelpUiState())
    val uiState: StateFlow<HelpUiState> = _uiState.asStateFlow()

    init {
        val today = LocalDate.now()
        viewModelScope.launch {
            combine(
                realmRepository.observe(),
                leaseRepository.observeLeases(),
                propertyRepository.observeProperties(),
                tenantRepository.observeTenants(),
                rentRepository.observeMonthlyRents(today.year, today.monthValue),
            ) { organization, leases, properties, tenants, rents ->
                FirstStepsSnapshot(
                    hasOrganization = organization != null,
                    hasLeaseTemplate = leases.isNotEmpty(),
                    hasProperty = properties.isNotEmpty(),
                    hasTenant = tenants.isNotEmpty(),
                    hasRent = rents.isNotEmpty(),
                )
            }.collect { snapshot ->
                _uiState.update {
                    it.copy(steps = firstStepsProgress(snapshot), loading = false)
                }
            }
        }
        viewModelScope.launch {
            firstStepsStorage.collapsed.collect { collapsed ->
                _uiState.update { it.copy(collapsed = collapsed) }
            }
        }
    }

    fun toggleCollapsed() {
        val collapsed = !_uiState.value.collapsed
        _uiState.update { it.copy(collapsed = collapsed) }
        viewModelScope.launch {
            firstStepsStorage.setCollapsed(collapsed)
        }
    }
}
