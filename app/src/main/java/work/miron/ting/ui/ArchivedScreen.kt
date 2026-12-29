package work.miron.ting.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.unit.dp
import work.miron.ting.config.RetentionPreferences
import work.miron.ting.data.AlertEntity
import work.miron.ting.ui.theme.appendTingBrand

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun ArchivedScreen(
    archivedAlerts: List<AlertEntity>,
    onBack: () -> Unit,
    onRestore: (List<Long>) -> Unit,
    onDeletePermanently: (List<Long>) -> Unit,
    onDeleteAllPermanently: () -> Unit,
) {
    var confirmDeleteAll by remember { mutableStateOf(false) }
    var selectedIds by remember { mutableStateOf(emptySet<Long>()) }
    val validSelectedIds = selectedIds.filter { id -> archivedAlerts.any { it.id == id } }.toSet()
    val inSelectionMode = validSelectedIds.isNotEmpty()

    if (confirmDeleteAll) {
        AlertDialog(
            onDismissRequest = { confirmDeleteAll = false },
            title = { Text("Delete all archived alerts?") },
            text = {
                Text(
                    "This permanently deletes all ${pluralizeAlerts(archivedAlerts.size)} in Archived. " +
                        "Live inbox alerts are unaffected.",
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmDeleteAll = false
                        selectedIds = emptySet()
                        onDeleteAllPermanently()
                    },
                    modifier = Modifier.testTag("confirm_delete_all_archived"),
                ) {
                    Text("Delete all")
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmDeleteAll = false }) {
                    Text("Cancel")
                }
            },
        )
    }

    Scaffold(
        topBar = {
            if (inSelectionMode) {
                TopAppBar(
                    title = { Text("${validSelectedIds.size} selected") },
                    navigationIcon = {
                        IconButton(
                            onClick = { selectedIds = emptySet() },
                            modifier = Modifier.testTag("archived_clear_selection_button"),
                        ) {
                            Icon(Icons.Default.Close, contentDescription = "Exit selection")
                        }
                    },
                    actions = {
                        IconButton(
                            onClick = {
                                val ids = validSelectedIds.toList()
                                selectedIds = emptySet()
                                onRestore(ids)
                            },
                            modifier = Modifier.testTag("restore_selected_archived_button"),
                        ) {
                            Icon(Icons.Default.Restore, contentDescription = "Restore selected")
                        }
                        IconButton(
                            onClick = {
                                val ids = validSelectedIds.toList()
                                selectedIds = emptySet()
                                onDeletePermanently(ids)
                            },
                            modifier = Modifier.testTag("delete_selected_archived_button"),
                        ) {
                            Icon(Icons.Default.Delete, contentDescription = "Delete selected permanently")
                        }
                    },
                )
            } else {
                TopAppBar(
                    title = { Text("Archived") },
                    navigationIcon = {
                        IconButton(onClick = onBack, modifier = Modifier.testTag("archived_back_button")) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                        }
                    },
                    actions = {
                        if (archivedAlerts.isNotEmpty()) {
                            TextButton(
                                onClick = { confirmDeleteAll = true },
                                modifier = Modifier.testTag("delete_all_archived_button"),
                            ) {
                                Text("Delete all")
                            }
                        }
                    },
                )
            }
        },
    ) { padding ->
        Column(
            modifier =
                Modifier
                    .fillMaxSize()
                    .padding(padding),
        ) {
            Text(
                text =
                    "Archived alerts are permanently deleted " +
                        "${RetentionPreferences.DEFAULT_ARCHIVE_MAX_AGE_DAYS} days after archiving.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp)
                        .testTag("archived_retention_notice"),
            )
            if (archivedAlerts.isEmpty()) {
                Column(
                    modifier =
                        Modifier
                            .fillMaxSize()
                            .padding(24.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        text = "No archived alerts",
                        style = MaterialTheme.typography.titleMedium,
                    )
                }
            } else {
                LazyColumn(
                    modifier =
                        Modifier
                            .fillMaxSize()
                            .padding(horizontal = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(archivedAlerts, key = { it.id }) { alert ->
                        val isSelected = alert.id in validSelectedIds
                        val toggleSelection = {
                            selectedIds =
                                if (isSelected) {
                                    validSelectedIds - alert.id
                                } else {
                                    validSelectedIds + alert.id
                                }
                        }
                        Card(
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .combinedClickable(
                                        onClick = { if (inSelectionMode) toggleSelection() },
                                        onLongClick = toggleSelection,
                                    ).testTag("archived_alert_${alert.id}"),
                        ) {
                            Row(
                                modifier =
                                    Modifier
                                        .fillMaxWidth()
                                        .padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                if (inSelectionMode) {
                                    Checkbox(
                                        checked = isSelected,
                                        onCheckedChange = { toggleSelection() },
                                        modifier = Modifier.testTag("select_archived_${alert.id}"),
                                    )
                                }
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text =
                                            if (alert.title.isBlank()) {
                                                buildAnnotatedString {
                                                    appendTingBrand()
                                                    append(" alert")
                                                }
                                            } else {
                                                AnnotatedString(alert.title)
                                            },
                                        style = MaterialTheme.typography.titleSmall,
                                    )
                                    if (alert.body.isNotBlank()) {
                                        Text(
                                            text = alert.body,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                    if (alert.source.isNotBlank()) {
                                        Text(
                                            text = alert.source,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                                if (!inSelectionMode) {
                                    IconButton(
                                        onClick = { onRestore(listOf(alert.id)) },
                                        modifier = Modifier.testTag("restore_archived_${alert.id}"),
                                    ) {
                                        Icon(Icons.Default.Restore, contentDescription = "Restore alert")
                                    }
                                    IconButton(
                                        onClick = { onDeletePermanently(listOf(alert.id)) },
                                        modifier = Modifier.testTag("delete_archived_${alert.id}"),
                                    ) {
                                        Icon(Icons.Default.Delete, contentDescription = "Delete permanently")
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
