package com.example.ui.screens

import android.text.format.DateUtils
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.QrEntryEntity

private data class BatchTitleExportGroup(
    val key: String,
    /** null = all scanned entries, "" = untitled entries, otherwise exact trimmed batchTitle */
    val titleFilter: String?,
    val displayLabel: String,
    val entries: List<QrEntryEntity>,
    val latestTimestamp: Long,
    val isActiveBatchTitle: Boolean
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BatchExportSheet(
    savedScannedEntries: List<QrEntryEntity>,
    activeBatchTitle: String,
    onDismiss: () -> Unit,
    onSaveCsv: (entries: List<QrEntryEntity>, titleFilter: String?) -> Unit,
    onShareCsv: (entries: List<QrEntryEntity>, titleFilter: String?) -> Unit
) {
    val allLabel = stringResource(R.string.batch_export_all_titles)
    val untitledLabel = stringResource(R.string.batch_export_untitled)
    val trimmedActive = activeBatchTitle.trim()

    val groups = remember(savedScannedEntries, trimmedActive, allLabel, untitledLabel) {
        if (savedScannedEntries.isEmpty()) {
            emptyList()
        } else {
            val groupedByTitle = savedScannedEntries
                .groupBy { it.batchTitle.trim() }
                .entries
                .sortedWith(
                    compareByDescending<Map.Entry<String, List<QrEntryEntity>>> {
                        trimmedActive.isNotEmpty() && it.key == trimmedActive
                    }.thenByDescending { entry ->
                        entry.value.maxOfOrNull { it.timestamp } ?: 0L
                    }
                )

            buildList {
                if (groupedByTitle.size > 1) {
                    add(
                        BatchTitleExportGroup(
                            key = "__ALL__",
                            titleFilter = null,
                            displayLabel = allLabel,
                            entries = savedScannedEntries,
                            latestTimestamp = savedScannedEntries.maxOfOrNull { it.timestamp } ?: 0L,
                            isActiveBatchTitle = false
                        )
                    )
                }
                for ((title, entries) in groupedByTitle) {
                    val isUntitled = title.isEmpty()
                    add(
                        BatchTitleExportGroup(
                            key = if (isUntitled) "__UNTITLED__" else "title:$title",
                            titleFilter = title,
                            displayLabel = if (isUntitled) untitledLabel else title,
                            entries = entries,
                            latestTimestamp = entries.maxOfOrNull { it.timestamp } ?: 0L,
                            isActiveBatchTitle = !isUntitled && title == trimmedActive
                        )
                    )
                }
            }
        }
    }

    val initialKey = remember(groups, trimmedActive) {
        groups.firstOrNull { it.isActiveBatchTitle }?.key
            ?: groups.firstOrNull()?.key
    }
    var selectedKey by remember(initialKey) { mutableStateOf(initialKey) }
    val selectedGroup = groups.firstOrNull { it.key == selectedKey } ?: groups.firstOrNull()

    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLowest
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = stringResource(R.string.batch_export_title),
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = stringResource(R.string.batch_export_subtitle),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            if (groups.isEmpty()) {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = stringResource(R.string.batch_export_empty),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(16.dp)
                    )
                }
            } else {
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 320.dp)
                ) {
                    items(groups, key = { it.key }) { group ->
                        val isSelected = selectedGroup?.key == group.key
                        val countText = if (group.entries.size == 1) {
                            stringResource(R.string.batch_export_count_one)
                        } else {
                            stringResource(R.string.batch_export_count_many, group.entries.size)
                        }
                        val relativeTime = DateUtils.getRelativeTimeSpanString(
                            group.latestTimestamp,
                            System.currentTimeMillis(),
                            DateUtils.MINUTE_IN_MILLIS
                        ).toString()

                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = if (isSelected) {
                                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                            } else {
                                MaterialTheme.colorScheme.surfaceContainerLow
                            },
                            border = BorderStroke(
                                width = if (isSelected) 1.5.dp else 1.dp,
                                color = if (isSelected) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)
                                }
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .clickable { selectedKey = group.key }
                                .testTag("batch_export_option_${group.key}")
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                RadioButton(
                                    selected = isSelected,
                                    onClick = { selectedKey = group.key }
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Text(
                                            text = group.displayLabel,
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f, fill = false)
                                        )
                                        if (group.isActiveBatchTitle) {
                                            Surface(
                                                color = MaterialTheme.colorScheme.primary,
                                                shape = RoundedCornerShape(6.dp)
                                            ) {
                                                Text(
                                                    text = stringResource(R.string.batch_export_current_badge),
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onPrimary,
                                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                                )
                                            }
                                        }
                                    }
                                    Text(
                                        text = "$countText · $relativeTime",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                FilledTonalButton(
                    onClick = {
                        selectedGroup?.let { group ->
                            onSaveCsv(group.entries, group.titleFilter)
                        }
                    },
                    enabled = selectedGroup != null,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("batch_export_save_csv_button")
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_download),
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(stringResource(R.string.history_export_csv_save), maxLines = 1)
                }
                OutlinedButton(
                    onClick = {
                        selectedGroup?.let { group ->
                            onShareCsv(group.entries, group.titleFilter)
                        }
                    },
                    enabled = selectedGroup != null,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("batch_export_share_csv_button")
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_share),
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(stringResource(R.string.history_export_csv_share), maxLines = 1)
                }
            }
        }
    }
}
