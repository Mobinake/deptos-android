package com.deptos.android.feature.help

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.deptos.android.R

private data class HelpEntry(
    @param:StringRes val titleRes: Int,
    @param:StringRes val bodyRes: Int,
)

private val glossaryEntries = listOf(
    HelpEntry(R.string.help_glossary_organization_title, R.string.help_glossary_organization_body),
    HelpEntry(R.string.help_glossary_lease_template_title, R.string.help_glossary_lease_template_body),
    HelpEntry(R.string.help_glossary_property_title, R.string.help_glossary_property_body),
    HelpEntry(R.string.help_glossary_rent_title, R.string.help_glossary_rent_body),
    HelpEntry(R.string.help_glossary_expenses_title, R.string.help_glossary_expenses_body),
    HelpEntry(R.string.help_glossary_carried_balance_title, R.string.help_glossary_carried_balance_body),
    HelpEntry(R.string.help_glossary_deposit_title, R.string.help_glossary_deposit_body),
    HelpEntry(R.string.help_glossary_offline_title, R.string.help_glossary_offline_body),
    HelpEntry(R.string.help_glossary_owner_title, R.string.help_glossary_owner_body),
)

private val faqEntries = listOf(
    HelpEntry(R.string.help_faq_online_title, R.string.help_faq_online_body),
    HelpEntry(R.string.help_faq_renewal_title, R.string.help_faq_renewal_body),
    HelpEntry(R.string.help_faq_sync_title, R.string.help_faq_sync_body),
    HelpEntry(R.string.help_faq_roles_title, R.string.help_faq_roles_body),
    HelpEntry(R.string.help_faq_data_title, R.string.help_faq_data_body),
)

@Composable
fun HelpScreen(viewModel: HelpViewModel = hiltViewModel()) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    HelpContent(state = state)
}

@Composable
fun HelpContent(state: HelpUiState) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = stringResource(R.string.help_title),
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = stringResource(R.string.help_subtitle),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        item {
            HelpCard(
                title = stringResource(R.string.help_tutorial_title),
                intro = stringResource(R.string.help_tutorial_intro),
            ) {
                state.steps.forEachIndexed { index, step ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.Top,
                    ) {
                        Text(
                            text = "${index + 1}.",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(step.step.titleRes),
                                style = MaterialTheme.typography.titleSmall,
                            )
                            Text(
                                text = stringResource(step.step.descriptionRes),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                text = stringResource(
                                    if (step.completed) {
                                        R.string.help_tutorial_step_done
                                    } else {
                                        R.string.help_tutorial_step_pending
                                    },
                                ),
                                style = MaterialTheme.typography.labelSmall,
                                color = if (step.completed) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                            )
                        }
                    }
                }
            }
        }
        item {
            HelpCard(
                title = stringResource(R.string.help_glossary_title),
                intro = stringResource(R.string.help_glossary_intro),
            ) {
                glossaryEntries.forEach { entry -> HelpEntryRow(entry) }
            }
        }
        item {
            HelpCard(
                title = stringResource(R.string.help_faq_title),
                intro = stringResource(R.string.help_faq_intro),
            ) {
                faqEntries.forEach { entry -> HelpEntryRow(entry) }
            }
        }
    }
}

@Composable
private fun HelpCard(
    title: String,
    intro: String,
    content: @Composable () -> Unit,
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = intro,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            content()
        }
    }
}

@Composable
private fun HelpEntryRow(entry: HelpEntry) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            text = stringResource(entry.titleRes),
            style = MaterialTheme.typography.titleSmall,
        )
        Text(
            text = stringResource(entry.bodyRes),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
