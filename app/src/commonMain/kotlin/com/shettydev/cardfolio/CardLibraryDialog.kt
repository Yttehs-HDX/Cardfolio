package com.shettydev.cardfolio

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/**
 * Card library browser with a name/provider/category search. Search stays part of the
 * dialog's scrollable body so the dialog keeps working on short screens.
 */
@Composable
internal fun CardLibraryDialog(
    library: List<DisplayCardRow>,
    walletEntryIds: Set<String>,
    referenceCount: (String) -> Int,
    onAdd: (String) -> Unit,
    onDelete: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var query by rememberSaveable { mutableStateOf("") }
    var deleteEntry by remember { mutableStateOf<DisplayCardRow?>(null) }
    val categoryLabels = library.associate { it.entry.id to cardCategoryLabel(it.entry.category) }
    val filtered = remember(library, query, categoryLabels) {
        val term = query.trim()
        if (term.isEmpty()) library else library.filter { card ->
            listOf(
                card.entry.name,
                card.entry.provider,
                card.entry.category,
                categoryLabels[card.entry.id].orEmpty(),
                card.entry.description,
            ).any { it.contains(term, ignoreCase = true) }
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(CardfolioResources.string.library_title)) },
        text = {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    modifier = Modifier.fillMaxWidth().testTag("library-search"),
                    placeholder = { Text(stringResource(CardfolioResources.string.library_search_placeholder)) },
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                    trailingIcon = {
                        if (query.isNotEmpty()) {
                            IconButton(onClick = { query = "" }) {
                                Icon(Icons.Default.Close, stringResource(CardfolioResources.string.library_search_clear))
                            }
                        }
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp),
                )
                Spacer(Modifier.height(8.dp))
                when {
                    library.isEmpty() -> LibraryEmptyState()
                    filtered.isEmpty() -> LibraryNoResults()
                    else -> filtered.forEach { card ->
                        val inWallet = card.entry.id in walletEntryIds
                        Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                            CardFaceThumbnail(card.toDisplayCard())
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    card.entry.name.ifBlank { stringResource(CardfolioResources.string.state_unnamed_card) },
                                    style = MaterialTheme.typography.titleSmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    stringResource(if (inWallet) CardfolioResources.string.library_in_wallet else CardfolioResources.string.library_not_in_wallet),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            TextButton(enabled = !inWallet, onClick = { onAdd(card.entry.id) }) {
                                Text(stringResource(CardfolioResources.string.library_add))
                            }
                            val deleteDescription = stringResource(CardfolioResources.string.library_delete_description, card.entry.name)
                            IconButton(
                                onClick = { deleteEntry = card },
                                modifier = Modifier.semantics { contentDescription = deleteDescription },
                            ) {
                                Icon(
                                    Icons.Default.Delete,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        if (card != filtered.last()) HorizontalDivider()
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(CardfolioResources.string.action_close)) } },
    )
    deleteEntry?.let { card ->
        val count = referenceCount(card.entry.id)
        AlertDialog(
            onDismissRequest = { deleteEntry = null },
            title = { Text(stringResource(CardfolioResources.string.library_delete_title)) },
            text = {
                Text(
                    stringResource(
                        CardfolioResources.string.library_delete_body,
                        card.entry.name,
                        pluralStringResource(CardfolioResources.plurals.profile_references_count, count, count),
                    )
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onDelete(card.entry.id)
                        deleteEntry = null
                    },
                    colors = androidx.compose.material3.ButtonDefaults.textButtonColors(
                        contentColor = MaterialTheme.colorScheme.error,
                    ),
                ) { Text(stringResource(CardfolioResources.string.library_delete_confirm)) }
            },
            dismissButton = {
                TextButton(onClick = { deleteEntry = null }) { Text(stringResource(CardfolioResources.string.action_cancel)) }
            },
        )
    }
}

@Composable
private fun LibraryEmptyState() {
    Column(
        Modifier.fillMaxWidth().padding(vertical = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(
            Icons.Default.PhotoLibrary,
            contentDescription = null,
            modifier = Modifier.size(40.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(stringResource(CardfolioResources.string.library_empty), style = MaterialTheme.typography.titleMedium)
        Text(
            stringResource(CardfolioResources.string.library_empty_body),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun LibraryNoResults() {
    Column(
        Modifier.fillMaxWidth().padding(vertical = 28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Icon(
            Icons.Default.Search,
            contentDescription = null,
            modifier = Modifier.size(32.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(stringResource(CardfolioResources.string.library_search_empty), style = MaterialTheme.typography.titleMedium)
        Text(
            stringResource(CardfolioResources.string.library_search_empty_body),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
