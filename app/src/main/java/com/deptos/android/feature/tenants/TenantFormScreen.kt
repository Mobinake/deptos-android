package com.deptos.android.feature.tenants

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.deptos.android.R
import com.deptos.android.domain.model.Property
import com.deptos.android.ui.CollapsibleSection
import com.deptos.android.ui.DatePickerField
import com.deptos.android.ui.DuplicateResourceKind
import com.deptos.android.ui.DuplicateWarningBanner
import com.deptos.android.ui.FormErrorScroller
import com.deptos.android.ui.LabeledCheckboxRow
import com.deptos.android.ui.messageText
import kotlinx.serialization.json.Json

private val TenantFormSaver: Saver<TenantForm, String> = Saver(
    save = { Json.encodeToString(it) },
    restore = { raw -> runCatching { Json.decodeFromString<TenantForm>(raw) }.getOrNull() },
)

private enum class TenantFormSection(val titleRes: Int, val defaultExpanded: Boolean) {
    PERSONAL(R.string.tenant_section_personal, true),
    ADDRESS(R.string.tenant_section_address, false),
    DATES(R.string.tenant_section_dates, true),
    LEASE(R.string.tenant_section_lease, true),
    BILLING(R.string.tenant_section_billing, true),
    CONTACTS(R.string.tenant_section_contacts, false),
    PROPERTIES(R.string.tenant_section_properties, true),
}

private const val KEY_TENANT_NAME = "tenant_name"
private const val KEY_TENANT_CAPITAL = "tenant_capital"
private const val KEY_TENANT_BEGIN_DATE = "tenant_begin_date"
private const val KEY_TENANT_LEASE_ID = "tenant_lease_id"
private const val KEY_TENANT_VAT_RATIO = "tenant_vat_ratio"
private const val KEY_TENANT_DISCOUNT = "tenant_discount"
private const val KEY_TENANT_DEPOSIT = "tenant_deposit"
private const val KEY_TENANT_CONTACT_ADD = "tenant_contact_add"
private const val KEY_TENANT_PROPERTY_ADD = "tenant_property_add"

private fun tenantContactKey(index: Int, field: String): String = "tenant_contact_${index}_$field"

private fun tenantPropertyKey(index: Int, field: String): String = "tenant_property_${index}_$field"

private fun tenantExpenseKey(propertyIndex: Int, expenseIndex: Int, field: String): String =
    "tenant_property_${propertyIndex}_expense_${expenseIndex}_$field"

private fun firstPropertyRentError(form: TenantForm): String? {
    form.properties.forEachIndexed { index, property ->
        if (property.hasRentValueError()) return tenantPropertyKey(index, "rent")
        if (property.hasEntryDateError()) return tenantPropertyKey(index, "entry")
        if (property.hasExitDateError()) return tenantPropertyKey(index, "exit")
        property.expenses.forEachIndexed { expenseIndex, expense ->
            if (expense.hasAmountError()) return tenantExpenseKey(index, expenseIndex, "amount")
            if (expense.hasBeginDateError()) return tenantExpenseKey(index, expenseIndex, "begin")
            if (expense.hasEndDateError()) return tenantExpenseKey(index, expenseIndex, "end")
        }
    }
    return null
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TenantFormScreen(
    state: TenantsUiState,
    onFormChange: (TenantForm) -> Unit,
    onSubmit: () -> Unit,
    onBack: () -> Unit,
    onClearError: () -> Unit,
    onOpenLeases: (() -> Unit)?,
    onOpenProperties: (() -> Unit)?,
) {
    val form = state.form
    val enabled = state.canWrite && !state.saving && !state.deleting
    val leaseOptions = state.leases.filter { it.serverId != null }
    val propertyOptions = state.properties.filter { it.serverId != null }
    val occupiedLabel = stringResource(R.string.property_status_occupied)
    val vacantLabel = stringResource(R.string.property_status_vacant)
    val buildingNamesById = remember(state.buildings) {
        state.buildings.mapNotNull { b -> b.serverId?.let { it to b.name } }.toMap()
    }
    var propertyBuildingFilterId by rememberSaveable(state.editingLocalId) { mutableStateOf<Int?>(null) }
    var propertySearchQuery by rememberSaveable(state.editingLocalId) { mutableStateOf("") }
    val leaseDropdownOptions = leaseOptions.map { lease ->
        TenantDropdownOption(
            id = lease.serverId.toString(),
            label = lease.name,
        )
    }
    val sortedPropertyOptions = remember(propertyOptions, buildingNamesById) {
        propertyOptions.sortedWith(
            compareBy<Property>(
                { it.parentId?.let(buildingNamesById::get).orEmpty().lowercase() },
                { it.floor.orEmpty().lowercase() },
                { it.name.lowercase() },
            ),
        )
    }
    val propertyDropdownOptions = sortedPropertyOptions.map { property ->
        val buildingLabel = property.parentId?.let(buildingNamesById::get)
        val floorLabel = property.floor?.trim()?.takeIf { it.isNotEmpty() }?.let {
            stringResource(R.string.property_floor_short, it)
        }
        val statusLabel = if (property.status == Property.STATUS_OCCUPIED) occupiedLabel else vacantLabel
        TenantDropdownOption(
            id = property.serverId.toString(),
            label = property.name,
            supporting = listOfNotNull(buildingLabel, floorLabel, statusLabel).joinToString(" · "),
        )
    }
    val filteredPropertyOptions = remember(
        sortedPropertyOptions,
        propertyDropdownOptions,
        propertyBuildingFilterId,
        propertySearchQuery,
        buildingNamesById,
    ) {
        val needle = propertySearchQuery.trim()
        sortedPropertyOptions.zip(propertyDropdownOptions)
            .filter { (prop, option) ->
                val matchesBuilding = propertyBuildingFilterId == null ||
                    prop.parentId == propertyBuildingFilterId ||
                    prop.serverId == propertyBuildingFilterId
                val matchesQuery = needle.isEmpty() ||
                    option.label.contains(needle, ignoreCase = true) ||
                    option.supporting.orEmpty().contains(needle, ignoreCase = true) ||
                    prop.parentId?.let(buildingNamesById::get).orEmpty().contains(needle, ignoreCase = true)
                matchesBuilding && matchesQuery
            }
            .map { it.second }
    }
    val initialForm = rememberSaveable(state.editingLocalId, saver = TenantFormSaver) { state.form }
    var showDiscardDialog by rememberSaveable { mutableStateOf(false) }
    val hasChanges = form != initialForm
    val defaultMask = TenantFormSection.entries.fold(0) { mask, section ->
        // why: al crear un inquilino nuevo el contacto principal debe estar visible sin expandir manualmente — #99
        val expanded = section.defaultExpanded ||
            (state.editingLocalId == null && section == TenantFormSection.CONTACTS)
        if (expanded) mask or (1 shl section.ordinal) else mask
    }
    var expandedMask by rememberSaveable(state.editingLocalId) { mutableStateOf(defaultMask) }
    val errorScroller = remember { FormErrorScroller() }
    fun sectionExpanded(section: TenantFormSection): Boolean = expandedMask and (1 shl section.ordinal) != 0
    fun toggleSection(section: TenantFormSection) {
        expandedMask = expandedMask xor (1 shl section.ordinal)
    }
    fun expandSection(section: TenantFormSection) {
        expandedMask = expandedMask or (1 shl section.ordinal)
    }
    val requestBack = {
        if (hasChanges) showDiscardDialog = true else onBack()
    }
    BackHandler(enabled = true) {
        if (!state.saving && !state.deleting) requestBack()
    }
    val contactErrorIndices = if (state.contactsError) form.contactNameErrorIndices() else emptySet()
    val propertyIdErrorIndices = if (state.propertiesError) form.propertyIdErrorIndices() else emptySet()
    val firstError: Pair<TenantFormSection, String>? = when {
        state.nameError -> TenantFormSection.PERSONAL to KEY_TENANT_NAME
        state.capitalError -> TenantFormSection.PERSONAL to KEY_TENANT_CAPITAL
        state.datesError -> TenantFormSection.DATES to KEY_TENANT_BEGIN_DATE
        state.leaseError -> TenantFormSection.LEASE to KEY_TENANT_LEASE_ID
        state.vatRatioError -> TenantFormSection.BILLING to KEY_TENANT_VAT_RATIO
        state.discountError -> TenantFormSection.BILLING to KEY_TENANT_DISCOUNT
        state.expectedDepositError -> TenantFormSection.BILLING to KEY_TENANT_DEPOSIT
        state.contactsError -> {
            val index = contactErrorIndices.minOrNull()
            TenantFormSection.CONTACTS to
                (index?.let { tenantContactKey(it, "name") } ?: KEY_TENANT_CONTACT_ADD)
        }
        state.propertiesError -> {
            val index = propertyIdErrorIndices.minOrNull()
            if (index != null) {
                TenantFormSection.PROPERTIES to tenantPropertyKey(index, "id")
            } else {
                TenantFormSection.PROPERTIES to KEY_TENANT_PROPERTY_ADD
            }
        }
        state.propertyRentError -> {
            val key = firstPropertyRentError(form)
            TenantFormSection.PROPERTIES to (key ?: KEY_TENANT_PROPERTY_ADD)
        }
        else -> null
    }
    LaunchedEffect(firstError) {
        val target = firstError ?: return@LaunchedEffect
        expandSection(target.first)
        errorScroller.scrollTo(target.second)
    }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            IconButton(
                onClick = requestBack,
                enabled = !state.saving,
                modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp),
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = stringResource(R.string.nav_back),
                )
            }
            Text(
                text = stringResource(if (state.editingLocalId == null) R.string.tenant_new else R.string.tenant_edit),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        state.duplicateWarning?.let { warning ->
            DuplicateWarningBanner(
                warning = warning,
                resourceKind = DuplicateResourceKind.TENANT,
            )
        }
        CollapsibleSection(
            title = stringResource(R.string.tenant_section_personal),
            expanded = sectionExpanded(TenantFormSection.PERSONAL),
            onToggle = { toggleSection(TenantFormSection.PERSONAL) },
            hasError = state.nameError || (form.isCompany && state.capitalError),
        ) {
            TenantField(
                value = form.name,
                label = stringResource(R.string.tenant_name),
                enabled = enabled,
                imeAction = ImeAction.Next,
                error = if (state.nameError) stringResource(R.string.tenant_error_name) else null,
                modifier = Modifier.bringIntoViewRequester(errorScroller.requester(KEY_TENANT_NAME)),
            ) { onFormChange(form.copy(name = it)) }
            TenantField(
                value = form.reference,
                label = stringResource(R.string.tenant_reference),
                enabled = enabled,
                imeAction = if (form.isCompany) ImeAction.Next else ImeAction.Done,
            ) { onFormChange(form.copy(reference = it)) }
            LabeledCheckboxRow(
                label = stringResource(R.string.tenant_is_company),
                checked = form.isCompany,
                enabled = enabled,
                onCheckedChange = { onFormChange(form.withCompany(it)) },
            )
            if (form.isCompany) {
                TenantField(
                    value = form.company,
                    label = stringResource(R.string.tenant_company),
                    enabled = enabled,
                    imeAction = ImeAction.Next,
                ) { onFormChange(form.copy(company = it)) }
                TenantField(
                    value = form.manager,
                    label = stringResource(R.string.tenant_manager),
                    enabled = enabled,
                    imeAction = ImeAction.Next,
                ) { onFormChange(form.copy(manager = it)) }
                TenantField(
                    value = form.legalForm,
                    label = stringResource(R.string.tenant_legal_form),
                    enabled = enabled,
                    imeAction = ImeAction.Next,
                ) { onFormChange(form.copy(legalForm = it)) }
                TenantField(
                    value = form.taxId,
                    label = stringResource(R.string.tenant_tax_id),
                    enabled = enabled,
                    imeAction = ImeAction.Next,
                ) { onFormChange(form.copy(taxId = it)) }
                TenantField(
                    value = form.capital,
                    label = stringResource(R.string.tenant_capital),
                    enabled = enabled,
                    keyboardType = KeyboardType.Decimal,
                    imeAction = ImeAction.Done,
                    error = if (state.capitalError) stringResource(R.string.tenant_error_capital) else null,
                    modifier = Modifier.bringIntoViewRequester(errorScroller.requester(KEY_TENANT_CAPITAL)),
                ) { onFormChange(form.copy(capital = it)) }
            }
        }
        CollapsibleSection(
            title = stringResource(R.string.tenant_section_address),
            expanded = sectionExpanded(TenantFormSection.ADDRESS),
            onToggle = { toggleSection(TenantFormSection.ADDRESS) },
        ) {
            TenantField(
                value = form.street1,
                label = stringResource(R.string.tenant_street1),
                enabled = enabled,
                imeAction = ImeAction.Next,
            ) { onFormChange(form.copy(street1 = it)) }
            TenantField(
                value = form.street2,
                label = stringResource(R.string.tenant_street2),
                enabled = enabled,
                imeAction = ImeAction.Next,
            ) { onFormChange(form.copy(street2 = it)) }
            TenantField(
                value = form.zipCode,
                label = stringResource(R.string.tenant_zip),
                enabled = enabled,
                keyboardType = KeyboardType.Number,
                imeAction = ImeAction.Next,
            ) { onFormChange(form.copy(zipCode = it)) }
            TenantField(
                value = form.city,
                label = stringResource(R.string.tenant_city),
                enabled = enabled,
                imeAction = ImeAction.Next,
            ) { onFormChange(form.copy(city = it)) }
            TenantField(
                value = form.state,
                label = stringResource(R.string.tenant_state),
                enabled = enabled,
                imeAction = ImeAction.Next,
            ) { onFormChange(form.copy(state = it)) }
            TenantField(
                value = form.country,
                label = stringResource(R.string.tenant_country),
                enabled = enabled,
                imeAction = ImeAction.Done,
            ) { onFormChange(form.copy(country = it)) }
        }
        CollapsibleSection(
            title = stringResource(R.string.tenant_section_dates),
            expanded = sectionExpanded(TenantFormSection.DATES),
            onToggle = { toggleSection(TenantFormSection.DATES) },
            hasError = state.datesError,
        ) {
            DatePickerField(
                value = form.beginDate,
                label = stringResource(R.string.tenant_begin_date),
                enabled = enabled,
                error = if (state.datesError) stringResource(R.string.tenant_error_dates) else null,
                modifier = Modifier.bringIntoViewRequester(errorScroller.requester(KEY_TENANT_BEGIN_DATE)),
                onChange = { onFormChange(form.copy(beginDate = it)) },
            )
            DatePickerField(
                value = form.endDate,
                label = stringResource(R.string.tenant_end_date),
                enabled = enabled,
                error = if (state.datesError) stringResource(R.string.tenant_error_dates) else null,
                onChange = { onFormChange(form.copy(endDate = it)) },
            )
        }
        CollapsibleSection(
            title = stringResource(R.string.tenant_section_lease),
            expanded = sectionExpanded(TenantFormSection.LEASE),
            onToggle = { toggleSection(TenantFormSection.LEASE) },
            hasError = state.leaseError,
        ) {
            if (leaseOptions.isEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .bringIntoViewRequester(errorScroller.requester(KEY_TENANT_LEASE_ID)),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (state.leaseError) {
                        TenantErrorText(stringResource(R.string.tenant_error_lease))
                    }
                    TenantMutedText(stringResource(R.string.leases_empty_no_data))
                    if (onOpenLeases != null) {
                        OutlinedButton(onClick = onOpenLeases, enabled = enabled) {
                            Text(stringResource(R.string.tenant_go_to_leases))
                        }
                    }
                }
            } else {
                TenantDropdownField(
                    label = stringResource(R.string.tenant_lease),
                    selectedId = form.leaseId,
                    selectedFallback = if (form.leaseId.isBlank()) {
                        ""
                    } else {
                        stringResource(R.string.tenant_lease_unknown)
                    },
                    options = leaseDropdownOptions,
                    enabled = enabled,
                    error = if (state.leaseError) stringResource(R.string.tenant_error_lease) else null,
                    modifier = Modifier.bringIntoViewRequester(errorScroller.requester(KEY_TENANT_LEASE_ID)),
                    onSelect = { id ->
                        leaseOptions.firstOrNull { it.serverId.toString() == id }?.let { lease ->
                            onFormChange(form.withLeaseSelection(lease))
                        }
                    },
                )
            }
        }
        CollapsibleSection(
            title = stringResource(R.string.tenant_section_billing),
            expanded = sectionExpanded(TenantFormSection.BILLING),
            onToggle = { toggleSection(TenantFormSection.BILLING) },
            hasError = state.vatRatioError || state.discountError || state.expectedDepositError,
        ) {
            LabeledCheckboxRow(
                label = stringResource(R.string.tenant_is_vat),
                checked = form.isVat,
                enabled = enabled,
                onCheckedChange = { onFormChange(form.withVat(it)) },
            )
            if (form.isVat) {
                TenantField(
                    value = form.vatRatio,
                    label = stringResource(R.string.tenant_vat_ratio),
                    enabled = enabled,
                    keyboardType = KeyboardType.Decimal,
                    imeAction = ImeAction.Next,
                    helperText = stringResource(R.string.tenant_vat_ratio_helper),
                    error = if (state.vatRatioError) stringResource(R.string.tenant_error_vat) else null,
                    modifier = Modifier.bringIntoViewRequester(errorScroller.requester(KEY_TENANT_VAT_RATIO)),
                ) { onFormChange(form.copy(vatRatio = it)) }
            }
            TenantField(
                value = form.discount,
                label = stringResource(R.string.tenant_discount),
                enabled = enabled,
                keyboardType = KeyboardType.Decimal,
                imeAction = ImeAction.Next,
                helperText = stringResource(R.string.tenant_discount_helper),
                error = if (state.discountError) stringResource(R.string.tenant_error_discount) else null,
                modifier = Modifier.bringIntoViewRequester(errorScroller.requester(KEY_TENANT_DISCOUNT)),
            ) { onFormChange(form.copy(discount = it)) }
            TenantField(
                value = form.expectedSecurityDeposit,
                label = stringResource(R.string.tenant_expected_deposit),
                enabled = enabled,
                keyboardType = KeyboardType.Decimal,
                imeAction = ImeAction.Done,
                helperText = stringResource(R.string.tenant_expected_deposit_helper),
                error = if (state.expectedDepositError) {
                    stringResource(R.string.tenant_error_deposit)
                } else {
                    null
                },
                modifier = Modifier.bringIntoViewRequester(errorScroller.requester(KEY_TENANT_DEPOSIT)),
            ) { onFormChange(form.copy(expectedSecurityDeposit = it)) }
        }
        CollapsibleSection(
            title = stringResource(R.string.tenant_section_contacts),
            expanded = sectionExpanded(TenantFormSection.CONTACTS),
            onToggle = { toggleSection(TenantFormSection.CONTACTS) },
            hasError = state.contactsError,
        ) {
            if (state.contactsError) {
                TenantErrorText(stringResource(R.string.tenant_error_contacts))
            }
            form.contacts.forEachIndexed { index, contact ->
                val nameError = state.contactsError && contact.hasNameError()
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.medium,
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                    ),
                ) {
                    Column(
                        modifier = Modifier.padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        TenantField(
                            value = contact.name,
                            label = stringResource(R.string.tenant_contact_name),
                            enabled = enabled,
                            imeAction = ImeAction.Next,
                            error = if (nameError) stringResource(R.string.tenant_error_contact_name) else null,
                            modifier = Modifier.bringIntoViewRequester(
                                errorScroller.requester(tenantContactKey(index, "name")),
                            ),
                        ) { value ->
                            onFormChange(
                                form.copy(
                                    contacts = form.contacts.mapIndexed { i, item ->
                                        if (i == index) item.copy(name = value) else item
                                    },
                                ),
                            )
                        }
                        TenantField(
                            value = contact.email,
                            label = stringResource(R.string.tenant_contact_email),
                            enabled = enabled,
                            keyboardType = KeyboardType.Email,
                            imeAction = ImeAction.Next,
                        ) { value ->
                            onFormChange(
                                form.copy(
                                    contacts = form.contacts.mapIndexed { i, item ->
                                        if (i == index) item.copy(email = value) else item
                                    },
                                ),
                            )
                        }
                        TenantField(
                            value = contact.phone1,
                            label = stringResource(R.string.tenant_contact_phone1),
                            enabled = enabled,
                            keyboardType = KeyboardType.Phone,
                            imeAction = ImeAction.Next,
                        ) { value ->
                            onFormChange(
                                form.copy(
                                    contacts = form.contacts.mapIndexed { i, item ->
                                        if (i == index) item.copy(phone1 = value) else item
                                    },
                                ),
                            )
                        }
                        TenantField(
                            value = contact.phone2,
                            label = stringResource(R.string.tenant_contact_phone2),
                            enabled = enabled,
                            keyboardType = KeyboardType.Phone,
                            imeAction = ImeAction.Done,
                        ) { value ->
                            onFormChange(
                                form.copy(
                                    contacts = form.contacts.mapIndexed { i, item ->
                                        if (i == index) item.copy(phone2 = value) else item
                                    },
                                ),
                            )
                        }
                        TextButton(
                            enabled = enabled,
                            modifier = Modifier.heightIn(min = 48.dp),
                            onClick = {
                                onFormChange(
                                    form.copy(contacts = form.contacts.filterIndexed { i, _ -> i != index }),
                                )
                            },
                        ) {
                            Text(stringResource(R.string.tenant_contact_remove), color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            }
            TextButton(
                enabled = enabled,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .bringIntoViewRequester(errorScroller.requester(KEY_TENANT_CONTACT_ADD)),
                onClick = { onFormChange(form.copy(contacts = form.contacts + TenantContactForm())) },
            ) {
                Text(stringResource(R.string.tenant_contact_add))
            }
        }
        CollapsibleSection(
            title = stringResource(R.string.tenant_section_properties),
            expanded = sectionExpanded(TenantFormSection.PROPERTIES),
            onToggle = { toggleSection(TenantFormSection.PROPERTIES) },
            hasError = state.propertiesError || state.propertyRentError,
        ) {
            if (state.propertiesError) {
                TenantErrorText(stringResource(R.string.tenant_error_properties))
            }
            if (state.propertyRentError) {
                TenantErrorText(stringResource(R.string.tenant_error_property_rent))
            }
            if (propertyOptions.isEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .bringIntoViewRequester(errorScroller.requester(KEY_TENANT_PROPERTY_ADD)),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    TenantMutedText(stringResource(R.string.tenant_property_unavailable))
                    if (onOpenProperties != null) {
                        OutlinedButton(onClick = onOpenProperties, enabled = enabled) {
                            Text(stringResource(R.string.tenant_go_to_properties))
                        }
                    }
                }
            } else {
                if (state.buildings.isNotEmpty()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        FilterChip(
                            selected = propertyBuildingFilterId == null,
                            onClick = { propertyBuildingFilterId = null },
                            label = { Text(stringResource(R.string.properties_building_all)) },
                        )
                        state.buildings.forEach { building ->
                            val buildingId = building.serverId ?: return@forEach
                            FilterChip(
                                selected = propertyBuildingFilterId == buildingId,
                                onClick = { propertyBuildingFilterId = buildingId },
                                label = { Text(building.name) },
                            )
                        }
                    }
                }
                if (propertyOptions.size > 4 || state.buildings.isNotEmpty()) {
                    OutlinedTextField(
                        value = propertySearchQuery,
                        onValueChange = { propertySearchQuery = it },
                        label = { Text(stringResource(R.string.tenant_property_filter_search)) },
                        leadingIcon = {
                            Icon(imageVector = Icons.Filled.Search, contentDescription = null)
                        },
                        trailingIcon = if (propertySearchQuery.isNotEmpty()) {
                            {
                                IconButton(
                                    onClick = { propertySearchQuery = "" },
                                    modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Close,
                                        contentDescription = stringResource(R.string.search_clear_content_description),
                                    )
                                }
                            }
                        } else {
                            null
                        },
                        singleLine = true,
                        shape = MaterialTheme.shapes.medium,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
            form.properties.forEachIndexed { index, property ->
                val idError = state.propertiesError && property.hasIdError()
                val rentError = state.propertyRentError && property.hasRentValueError()
                val entryError = state.propertyRentError && property.hasEntryDateError()
                val exitError = state.propertyRentError && property.hasExitDateError()
                val selectedPropertyName = property.propertyId.toIntOrNull()?.let { id ->
                    state.properties.firstOrNull { it.serverId == id }?.name
                } ?: if (property.propertyId.isBlank()) {
                    ""
                } else {
                    stringResource(R.string.tenant_property_label, property.propertyId.toIntOrNull() ?: 0)
                }
                val optionsForRow = remember(filteredPropertyOptions, propertyDropdownOptions, property.propertyId) {
                    val selectedOption = propertyDropdownOptions.firstOrNull { it.id == property.propertyId }
                    if (selectedOption != null && filteredPropertyOptions.none { it.id == selectedOption.id }) {
                        listOf(selectedOption) + filteredPropertyOptions
                    } else {
                        filteredPropertyOptions
                    }
                }
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.medium,
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                    ),
                ) {
                    Column(
                        modifier = Modifier.padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        TenantDropdownField(
                            label = stringResource(R.string.tenant_property_select),
                            selectedId = property.propertyId,
                            selectedFallback = selectedPropertyName,
                            options = optionsForRow,
                            enabled = enabled && propertyOptions.isNotEmpty(),
                            error = if (idError) stringResource(R.string.tenant_error_property_select) else null,
                            modifier = Modifier.bringIntoViewRequester(
                                errorScroller.requester(tenantPropertyKey(index, "id")),
                            ),
                            onSelect = { id ->
                                propertyOptions.firstOrNull { it.serverId.toString() == id }?.let { option ->
                                    onFormChange(form.withPropertySelection(index, option))
                                }
                            },
                        )
                        TenantField(
                            value = property.rent,
                            label = stringResource(R.string.tenant_property_rent),
                            enabled = enabled,
                            keyboardType = KeyboardType.Decimal,
                            imeAction = ImeAction.Next,
                            error = if (rentError) stringResource(R.string.tenant_error_property_rent) else null,
                            modifier = Modifier.bringIntoViewRequester(
                                errorScroller.requester(tenantPropertyKey(index, "rent")),
                            ),
                        ) { value ->
                            onFormChange(
                                form.copy(
                                    properties = form.properties.mapIndexed { i, item ->
                                        if (i == index) item.copy(rent = value) else item
                                    },
                                ),
                            )
                        }
                        DatePickerField(
                            value = property.entryDate,
                            label = stringResource(R.string.tenant_property_entry_date),
                            enabled = enabled,
                            clearable = true,
                            error = if (entryError) stringResource(R.string.tenant_error_date) else null,
                            modifier = Modifier.bringIntoViewRequester(
                                errorScroller.requester(tenantPropertyKey(index, "entry")),
                            ),
                            onChange = { value ->
                                onFormChange(
                                    form.copy(
                                        properties = form.properties.mapIndexed { i, item ->
                                            if (i == index) item.copy(entryDate = value) else item
                                        },
                                    ),
                                )
                            },
                        )
                        DatePickerField(
                            value = property.exitDate,
                            label = stringResource(R.string.tenant_property_exit_date),
                            enabled = enabled,
                            clearable = true,
                            error = if (exitError) stringResource(R.string.tenant_error_date) else null,
                            modifier = Modifier.bringIntoViewRequester(
                                errorScroller.requester(tenantPropertyKey(index, "exit")),
                            ),
                            onChange = { value ->
                                onFormChange(
                                    form.copy(
                                        properties = form.properties.mapIndexed { i, item ->
                                            if (i == index) item.copy(exitDate = value) else item
                                        },
                                    ),
                                )
                            },
                        )
                        Text(
                            stringResource(R.string.tenant_property_expenses),
                            style = MaterialTheme.typography.labelLarge,
                        )
                        property.expenses.forEachIndexed { expenseIndex, expense ->
                            val amountError = state.propertyRentError && expense.hasAmountError()
                            val beginError = state.propertyRentError && expense.hasBeginDateError()
                            val endError = state.propertyRentError && expense.hasEndDateError()
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                TenantField(
                                    value = expense.title,
                                    label = stringResource(R.string.tenant_expense_title),
                                    enabled = enabled,
                                    imeAction = ImeAction.Next,
                                ) { v ->
                                    onFormChange(
                                        form.copy(
                                            properties = form.properties.mapIndexed { i, item ->
                                                if (i == index) {
                                                    item.copy(
                                                        expenses = item.expenses.mapIndexed { j, row ->
                                                            if (j == expenseIndex) row.copy(title = v) else row
                                                        },
                                                    )
                                                } else {
                                                    item
                                                }
                                            },
                                        ),
                                    )
                                }
                                TenantField(
                                    value = expense.amount,
                                    label = stringResource(R.string.tenant_expense_amount),
                                    enabled = enabled,
                                    keyboardType = KeyboardType.Decimal,
                                    imeAction = ImeAction.Next,
                                    helperText = stringResource(R.string.tenant_expense_amount_helper),
                                    error = if (amountError) {
                                        stringResource(R.string.tenant_error_property_rent)
                                    } else {
                                        null
                                    },
                                    modifier = Modifier.bringIntoViewRequester(
                                        errorScroller.requester(tenantExpenseKey(index, expenseIndex, "amount")),
                                    ),
                                ) { v ->
                                    onFormChange(
                                        form.copy(
                                            properties = form.properties.mapIndexed { i, item ->
                                                if (i == index) {
                                                    item.copy(
                                                        expenses = item.expenses.mapIndexed { j, row ->
                                                            if (j == expenseIndex) row.copy(amount = v) else row
                                                        },
                                                    )
                                                } else {
                                                    item
                                                }
                                            },
                                        ),
                                    )
                                }
                                DatePickerField(
                                    value = expense.beginDate,
                                    label = stringResource(R.string.tenant_expense_begin_date),
                                    enabled = enabled,
                                    clearable = true,
                                    error = if (beginError) stringResource(R.string.tenant_error_date) else null,
                                    modifier = Modifier.bringIntoViewRequester(
                                        errorScroller.requester(tenantExpenseKey(index, expenseIndex, "begin")),
                                    ),
                                    onChange = { v ->
                                        onFormChange(
                                            form.copy(
                                                properties = form.properties.mapIndexed { i, item ->
                                                    if (i == index) {
                                                        item.copy(
                                                            expenses = item.expenses.mapIndexed { j, row ->
                                                                if (j == expenseIndex) row.copy(beginDate = v) else row
                                                            },
                                                        )
                                                    } else {
                                                        item
                                                    }
                                                },
                                            ),
                                        )
                                    },
                                )
                                DatePickerField(
                                    value = expense.endDate,
                                    label = stringResource(R.string.tenant_expense_end_date),
                                    enabled = enabled,
                                    clearable = true,
                                    error = if (endError) stringResource(R.string.tenant_error_date) else null,
                                    modifier = Modifier.bringIntoViewRequester(
                                        errorScroller.requester(tenantExpenseKey(index, expenseIndex, "end")),
                                    ),
                                    onChange = { v ->
                                        onFormChange(
                                            form.copy(
                                                properties = form.properties.mapIndexed { i, item ->
                                                    if (i == index) {
                                                        item.copy(
                                                            expenses = item.expenses.mapIndexed { j, row ->
                                                                if (j == expenseIndex) row.copy(endDate = v) else row
                                                            },
                                                        )
                                                    } else {
                                                        item
                                                    }
                                                },
                                            ),
                                        )
                                    },
                                )
                                TextButton(
                                    enabled = enabled,
                                    modifier = Modifier.heightIn(min = 48.dp),
                                    onClick = {
                                        onFormChange(
                                            form.copy(
                                                properties = form.properties.mapIndexed { i, item ->
                                                    if (i == index) {
                                                        item.copy(
                                                            expenses = item.expenses.filterIndexed { j, _ ->
                                                                j != expenseIndex
                                                            },
                                                        )
                                                    } else {
                                                        item
                                                    }
                                                },
                                            ),
                                        )
                                    },
                                ) {
                                    Text(
                                        stringResource(R.string.tenant_expense_remove),
                                        color = MaterialTheme.colorScheme.error,
                                    )
                                }
                            }
                        }
                        TextButton(
                            enabled = enabled,
                            modifier = Modifier.heightIn(min = 48.dp),
                            onClick = {
                                onFormChange(
                                    form.copy(
                                        properties = form.properties.mapIndexed { i, item ->
                                            if (i == index) item.copy(expenses = item.expenses + ExpenseForm()) else item
                                        },
                                    ),
                                )
                            },
                        ) {
                            Text(stringResource(R.string.tenant_expense_add))
                        }
                        TextButton(
                            enabled = enabled,
                            modifier = Modifier.heightIn(min = 48.dp),
                            onClick = {
                                onFormChange(
                                    form.copy(properties = form.properties.filterIndexed { i, _ -> i != index }),
                                )
                            },
                        ) {
                            Text(stringResource(R.string.tenant_property_remove), color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            }
            if (propertyOptions.isNotEmpty()) {
                TextButton(
                    enabled = enabled,
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .bringIntoViewRequester(errorScroller.requester(KEY_TENANT_PROPERTY_ADD)),
                    onClick = { onFormChange(form.addProperty(propertyOptions.firstOrNull())) },
                ) {
                    Text(stringResource(R.string.tenant_property_add))
                }
            }
        }
        state.error?.let { error ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = error.messageText(),
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.weight(1f),
                )
                TextButton(
                    onClick = onClearError,
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text(stringResource(R.string.tenant_cancel))
                }
            }
        }
        if (state.canWrite) {
            Button(
                onClick = onSubmit,
                enabled = !state.saving,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp),
            ) {
                Text(
                    stringResource(
                        when {
                            state.saving -> R.string.tenant_saving
                            state.duplicateWarning != null -> R.string.duplicate_warning_save_anyway
                            else -> R.string.tenant_save
                        },
                    ),
                )
            }
        }
    }
    if (showDiscardDialog) {
        AlertDialog(
            onDismissRequest = { showDiscardDialog = false },
            title = { Text(stringResource(R.string.form_discard_title)) },
            text = { Text(stringResource(R.string.form_discard_message)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showDiscardDialog = false
                        onBack()
                    },
                ) {
                    Text(stringResource(R.string.form_discard_confirm))
                }
            },
            dismissButton = {
                TextButton(onClick = { showDiscardDialog = false }) {
                    Text(stringResource(R.string.form_discard_cancel))
                }
            },
        )
    }
}
