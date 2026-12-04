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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import ru.opencode.safe.data.sync.ChangeEntry
import ru.opencode.safe.ui.components.EmptyState
import ru.opencode.safe.ui.components.GlassCard
import ru.opencode.safe.ui.components.SafeTopBar
import ru.opencode.safe.ui.components.SectionTitle
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Журнал изменений сейфа.
 *
 * Показывает, кто и что менял — на каком устройстве и когда. Это объясняет
 * пользователю, откуда в сейфе появились записи после синхронизации с другого
 * устройства, и позволяет заметить, что кто-то сломал что-то нечаянно.
 */
@Composable
fun ChangeLogScreen(
    changes: List<ChangeEntry>,
    onBack: () -> Unit,
) {
    Scaffold(containerColor = androidx.compose.ui.graphics.Color.Transparent) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 40.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item {
                SafeTopBar(
                    title = "История изменений",
                    subtitle = "Кто и что менял в сейфе",
                    onBack = onBack,
                )
            }

            if (changes.isEmpty()) {
                item {
                    EmptyState(
                        Icons.Rounded.History,
                        "Изменений пока нет",
                        "Здесь появится история: что добавляли, меняли и удаляли — и на каком устройстве.",
                    )
                }
            } else {
                item { SectionTitle("Последние изменения", Modifier.padding(top = 4.dp)) }
                items(changes, key = { it.id }) { entry ->
                    ChangeRow(entry)
                }
            }
        }
    }
}

@Composable
private fun ChangeRow(entry: ChangeEntry) {
    GlassCard(modifier = Modifier.fillMaxWidth()) {
        Row(modifier = Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            val (icon, tint) = when (entry.action) {
                ChangeEntry.Action.ADDED -> Icons.Rounded.Add to MaterialTheme.colorScheme.primary
                ChangeEntry.Action.CHANGED -> Icons.Rounded.Edit to MaterialTheme.colorScheme.primary
                ChangeEntry.Action.DELETED -> Icons.Rounded.DeleteOutline to MaterialTheme.colorScheme.error
                ChangeEntry.Action.RESTORED -> Icons.Rounded.Star to MaterialTheme.colorScheme.primary
            }
            Icon(icon, null, tint = tint, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    entry.title.ifBlank { "Без названия" },
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    "${actionLabel(entry.action)} · ${entry.deviceName}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Text(
                formatWhen(entry.at),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

private fun actionLabel(action: ChangeEntry.Action): String = when (action) {
    ChangeEntry.Action.ADDED -> "Добавлено"
    ChangeEntry.Action.CHANGED -> "Изменено"
    ChangeEntry.Action.DELETED -> "Удалено"
    ChangeEntry.Action.RESTORED -> "Пришло с другого устройства"
}

private fun formatWhen(millis: Long): String =
    SimpleDateFormat("dd.MM HH:mm", Locale.getDefault()).format(Date(millis))
