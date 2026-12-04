package ru.opencode.safe.ui.vault

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CallSplit
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import ru.opencode.safe.data.sync.VaultMerger
import ru.opencode.safe.ui.components.EmptyState
import ru.opencode.safe.ui.components.GlassCard
import ru.opencode.safe.ui.components.SafeTopBar
import ru.opencode.safe.ui.components.SectionTitle
import ru.opencode.safe.ui.components.mask
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Конфликты синхронизации.
 *
 * Одна и та же запись изменена на двух устройствах с одной и той же секунды —
 * выбрать автоматически нельзя, не потеряв чужую правку. Поэтому решение принимает
 * пользователь: какую версию оставить.
 */
@Composable
fun SyncConflictScreen(
    conflicts: List<VaultMerger.Conflict>,
    onBack: () -> Unit,
    onResolve: (VaultMerger.Conflict, Boolean) -> Unit,
) {
    Scaffold(containerColor = Color.Transparent) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 40.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                SafeTopBar(
                    title = "Конфликты синхронизации",
                    subtitle = "Одну запись изменили на двух устройствах",
                    onBack = onBack,
                )
            }

            if (conflicts.isEmpty()) {
                item {
                    EmptyState(
                        Icons.Rounded.CallSplit,
                        "Конфликтов нет",
                        "Все записи на устройствах согласованы.",
                    )
                }
            } else {
                item { SectionTitle("Нужно выбрать версию", Modifier.padding(top = 4.dp)) }
                items(conflicts, key = { it.id }) { conflict ->
                    ConflictCard(
                        conflict = conflict,
                        onKeepLocal = { onResolve(conflict, false) },
                        onTakeRemote = { onResolve(conflict, true) },
                    )
                }
            }
        }
    }
}

@Composable
private fun ConflictCard(
    conflict: VaultMerger.Conflict,
    onKeepLocal: () -> Unit,
    onTakeRemote: () -> Unit,
) {
    GlassCard(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                conflict.id.take(8),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(10.dp))
            VersionRow(
                title = "На этом устройстве",
                updatedAt = conflict.local.updatedAt,
                deleted = conflict.local.deleted,
                onPick = onKeepLocal,
                primary = true,
            )
            Spacer(Modifier.height(8.dp))
            VersionRow(
                title = "На другом устройстве",
                updatedAt = conflict.remote.updatedAt,
                deleted = conflict.remote.deleted,
                onPick = onTakeRemote,
                primary = false,
            )
        }
    }
}

@Composable
private fun VersionRow(
    title: String,
    updatedAt: Long,
    deleted: Boolean,
    onPick: () -> Unit,
    primary: Boolean,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(2.dp))
            Text(
                if (deleted) "Запись удалена" else formatWhen(updatedAt),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.width(8.dp))
        if (primary) {
            Button(onClick = onPick, shape = RoundedCornerShape(12.dp)) { Text("Оставить") }
        } else {
            OutlinedButton(onClick = onPick, shape = RoundedCornerShape(12.dp)) { Text("Взять") }
        }
    }
}

private fun formatWhen(millis: Long): String =
    SimpleDateFormat("dd.MM.yyyy HH:mm:ss", Locale.getDefault()).format(Date(millis))
