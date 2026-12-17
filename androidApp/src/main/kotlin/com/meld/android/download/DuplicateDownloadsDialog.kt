package com.meld.android.download

import android.net.Uri
import android.text.format.Formatter
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.metrolist.shared.generated.resources.Res
import com.metrolist.shared.generated.resources.cancel
import com.metrolist.shared.generated.resources.meld_duplicates_delete
import com.metrolist.shared.generated.resources.meld_duplicates_summary
import com.metrolist.shared.generated.resources.meld_duplicates_title
import com.metrolist.shared.generated.resources.unknown_artist
import org.jetbrains.compose.resources.stringResource

/**
 * Omar Music: the duplicate downloads, one block per track. Every copy but the first, the one most worth keeping,
 * starts checked; checked copies are deleted when the user confirms.
 */
@Composable
internal fun DuplicateDownloadsDialog(
    groups: List<List<DownloadCopy>>,
    onDelete: (Set<String>) -> Unit,
    onDismiss: () -> Unit,
) {
    var selected by remember(groups) { mutableStateOf(groups.flatMap { group -> group.drop(1).map { it.songId } }.toSet()) }
    val context = LocalContext.current
    val unknown = stringResource(Res.string.unknown_artist)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(Res.string.meld_duplicates_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(Res.string.meld_duplicates_summary, groups.size), style = MaterialTheme.typography.bodyMedium)
                LazyColumn(Modifier.heightIn(max = 460.dp)) {
                    groups.forEachIndexed { index, group ->
                        if (index > 0) item(key = "divider-$index") { HorizontalDivider(Modifier.padding(vertical = 6.dp)) }
                        items(group, key = { it.songId }) { copy ->
                            val checked = copy.songId in selected
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .clickable { selected = if (checked) selected - copy.songId else selected + copy.songId },
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Checkbox(
                                    checked = checked,
                                    onCheckedChange = { selected = if (it) selected + copy.songId else selected - copy.songId },
                                )
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        copy.title,
                                        style = MaterialTheme.typography.bodyLarge,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        listOfNotNull(
                                            copy.artist ?: unknown,
                                            copy.durationS?.let { "%d:%02d".format(it / 60, it % 60) },
                                            Formatter.formatShortFileSize(context, copy.fileSize),
                                        ).joinToString(" · "),
                                        style = MaterialTheme.typography.bodySmall,
                                        maxLines = 1,
                                    )
                                    Text(
                                        fileName(copy.filePath),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.MiddleEllipsis,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onDelete(selected) }, enabled = selected.isNotEmpty()) {
                Text(stringResource(Res.string.meld_duplicates_delete, selected.size))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(Res.string.cancel)) } },
    )
}

/** The file's own name, out of a path or a document URI ("…/document/primary%3AMusic%2FSong.m4a"). */
private fun fileName(path: String): String =
    (if (path.startsWith("content:")) Uri.parse(path).lastPathSegment else path)
        ?.substringAfterLast('/')
        ?.substringAfterLast(':')
        ?: path
