package com.deptos.android.feature.search

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.deptos.android.R
import com.deptos.android.domain.model.Lease
import com.deptos.android.domain.model.Property
import com.deptos.android.domain.model.Tenant
import com.deptos.android.ui.EmptyStateCard
import com.deptos.android.ui.messageText

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SearchScreen(
    onOpenProperty: (String?, Int?) -> Unit,
    onOpenLease: (String?, Int?) -> Unit,
    onOpenTenant: (String?, Int?) -> Unit,
    viewModel: SearchViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val results = state.visibleResults
    Column(
        modifier = Modifier
            .fillMaxSize()
            .imePadding()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        OutlinedTextField(
            value = state.query,
            onValueChange = viewModel::onQueryChange,
            label = { Text(stringResource(R.string.search_hint)) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { viewModel.submitSearch() }),
            trailingIcon = {
                Row {
                    if (state.query.isNotEmpty()) {
                        IconButton(onClick = viewModel::clearQuery) {
                            Icon(
                                Icons.Filled.Close,
                                contentDescription = stringResource(R.string.search_clear_query),
                            )
                        }
                    }
                    IconButton(onClick = viewModel::submitSearch) {
                        Icon(Icons.Filled.Search, contentDescription = stringResource(R.string.search_submit))
                    }
                }
            },
            modifier = Modifier.fillMaxWidth(),
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            SearchCategory.entries.forEach { category ->
                FilterChip(
                    selected = state.category == category,
                    onClick = { viewModel.onCategoryChange(category) },
                    label = { Text(searchCategoryLabel(category)) },
                )
            }
        }
        Text(
            text = searchModeMessage(state),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        state.error?.let { error ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = error.messageText(),
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier
                        .weight(1f)
                        .semantics { liveRegion = LiveRegionMode.Polite },
                )
                TextButton(onClick = viewModel::submitSearch) {
                    Text(stringResource(R.string.search_retry))
                }
                TextButton(onClick = viewModel::clearError) {
                    Text(stringResource(R.string.search_clear))
                }
            }
        }
        if (state.loadingRemote) {
            val loadingDescription = stringResource(R.string.loading_content_description)
            CircularProgressIndicator(
                modifier = Modifier
                    .padding(8.dp)
                    .semantics { contentDescription = loadingDescription },
            )
        }
        if (state.query.isBlank()) {
            if (state.recentQueries.isNotEmpty()) {
                Text(
                    text = stringResource(R.string.search_recent_title),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    state.recentQueries.forEach { recent ->
                        FilterChip(
                            selected = false,
                            onClick = { viewModel.onQueryChange(recent) },
                            label = { Text(recent) },
                        )
                    }
                }
            }
            EmptyStateCard(
                title = stringResource(R.string.search_initial_title),
                description = stringResource(R.string.search_initial_hint),
            )
            return@Column
        }
        if (results.isEmpty) {
            val categoryEmpty = state.hasCategoryFilter && !state.results.isEmpty
            EmptyStateCard(
                title = stringResource(R.string.search_empty_title),
                description = stringResource(
                    if (categoryEmpty) R.string.search_no_results_category else R.string.search_empty,
                ),
                actionLabel = stringResource(
                    if (categoryEmpty) R.string.search_show_all_categories else R.string.search_clear_query,
                ),
                onAction = {
                    if (categoryEmpty) {
                        viewModel.onCategoryChange(SearchCategory.ALL)
                    } else {
                        viewModel.clearQuery()
                    }
                },
            )
            return@Column
        }
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (results.properties.isNotEmpty()) {
                item { SectionTitle(stringResource(R.string.search_section_properties, results.properties.size)) }
                items(results.properties, key = { "property-${it.localId}" }) { property ->
                    PropertyResult(property) { onOpenProperty(property.localId, property.serverId) }
                }
            }
            if (results.leases.isNotEmpty()) {
                item { SectionTitle(stringResource(R.string.search_section_leases, results.leases.size)) }
                items(results.leases, key = { "lease-${it.localId}" }) { lease ->
                    LeaseResult(lease) { onOpenLease(lease.localId, lease.serverId) }
                }
            }
            if (results.tenants.isNotEmpty()) {
                item { SectionTitle(stringResource(R.string.search_section_tenants, results.tenants.size)) }
                items(results.tenants, key = { "tenant-${it.localId}" }) { tenant ->
                    TenantResult(tenant) { onOpenTenant(tenant.localId, tenant.serverId) }
                }
            }
        }
    }
}

@Composable
private fun searchCategoryLabel(category: SearchCategory): String = stringResource(
    when (category) {
        SearchCategory.ALL -> R.string.search_filter_all
        SearchCategory.PROPERTIES -> R.string.search_filter_properties
        SearchCategory.LEASES -> R.string.search_filter_leases
        SearchCategory.TENANTS -> R.string.search_filter_tenants
    },
)

@Composable
private fun searchModeMessage(state: SearchUiState): String = stringResource(
    when {
        state.loadingRemote -> R.string.search_remote_loading
        state.isRemote -> R.string.search_remote_results
        else -> R.string.search_local_hint
    },
)

@Composable
private fun SectionTitle(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.SemiBold,
    )
}

@Composable
private fun PropertyResult(property: Property, onClick: () -> Unit) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Text(property.name, style = MaterialTheme.typography.titleSmall)
            listOfNotNull(property.city, property.street1).joinToString(", ").takeIf { it.isNotBlank() }?.let {
                Text(it, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@Composable
private fun LeaseResult(lease: Lease, onClick: () -> Unit) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Text(lease.name, style = MaterialTheme.typography.titleSmall)
            lease.description?.takeIf { it.isNotBlank() }?.let {
                Text(it, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@Composable
private fun TenantResult(tenant: Tenant, onClick: () -> Unit) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Text(tenant.name, style = MaterialTheme.typography.titleSmall)
            listOfNotNull(tenant.reference, tenant.company, tenant.city)
                .filter { it.isNotBlank() }
                .joinToString(" · ")
                .takeIf { it.isNotBlank() }
                ?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
        }
    }
}
