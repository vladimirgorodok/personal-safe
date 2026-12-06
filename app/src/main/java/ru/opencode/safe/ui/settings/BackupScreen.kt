package ru.opencode.safe.ui.settings

import android.app.Activity
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import ru.opencode.safe.data.backup.DriveErrors
import ru.opencode.safe.ui.BackupState
import ru.opencode.safe.ui.components.GlassCard
import ru.opencode.safe.ui.components.contentWidth
import ru.opencode.safe.ui.components.rememberWindowWidth
import ru.opencode.safe.ui.components.SafeTopBar
import ru.opencode.safe.ui.components.horizontalPadding
import ru.opencode.safe.ui.drive.DriveAuth

/**
 * Резервная копия сейфа в Google Drive.
 *
 * Копия шифруется случайным ключом, который лежит рядом — отдельным файлом в скрытой папке
 * приложения. Поэтому фразу вводить не нужно: копия сохраняется сама после каждого изменения.
 * Взамен копию защищает доступ к Google-аккаунту.
 */
@Composable
fun BackupScreen(
    state: BackupState,
    accountEmail: String?,
    autoBackup: Boolean,
    activity: Activity?,
    onBack: () -> Unit,
    onAutoBackup: (Boolean) -> Unit,
    onRefresh: (String) -> Unit,
    onBackup: (String) -> Unit,
    onRestore: (String, String?) -> Unit,
    onRestorePrevious: (String) -> Unit = {},
    onOpenLink: (String) -> Unit,
) {
    val scope = rememberCoroutineScope()
    var phrase by remember { mutableStateOf("") }
    var localError by remember { mutableStateOf<String?>(null) }
    var pending by remember { mutableStateOf<CompletableDeferred<Intent>?>(null) }

    val resolver = rememberLauncherForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult(),
    ) { result ->
        val deferred = pending
        pending = null
        if (deferred != null) {
            val data = result.data
            if (result.resultCode == Activity.RESULT_OK && data != null) {
                deferred.complete(data)
            } else {
                deferred.completeExceptionally(IllegalStateException("Доступ к Google Drive не предоставлен"))
            }
        }
    }

    // Каждый запрос к Drive начинается с получения токена; при необходимости показываем экран согласия.
    val withToken: ((String) -> Unit) -> Unit = { action ->
        val act = activity
        if (act == null) {
            localError = "Нет доступа к окну приложения — закройте и откройте приложение заново"
        } else {
            localError = null
            scope.launch {
                val token = runCatching {
                    try {
                        DriveAuth.requestToken(act, accountEmail)
                    } catch (approval: DriveAuth.ApprovalRequired) {
                        val deferred = CompletableDeferred<Intent>()
                        pending = deferred
                        resolver.launch(
                            IntentSenderRequest.Builder(approval.pendingIntent.intentSender).build(),
                        )
                        DriveAuth.tokenFromIntent(act, deferred.await())
                    }
                }
                token.onSuccess(action).onFailure { e ->
                    localError = e.message ?: "Не удалось получить доступ к Google Drive"
                }
            }
        }
    }

    LaunchedEffect(Unit) { withToken { onRefresh(it) } }

    val stamp = state.remoteModified?.take(16)?.replace('T', ' ')
    val autoSaved = state.autoSavedAt?.take(16)?.replace('T', ' ')
    val autoLine = when {
        !autoBackup -> "Автоматическая копия выключена"
        !state.autoActive -> "Ждёт разрешения на доступ к Drive — нажмите «Сохранить сейчас»"
        autoSaved == null -> "Работает"
        else -> "Работает · последняя копия $autoSaved"
    }

    Scaffold(containerColor = Color.Transparent) { padding ->
        val windowWidth = rememberWindowWidth()
        val hPad = windowWidth.horizontalPadding()
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .imePadding()
                .contentWidth(windowWidth),
            contentPadding = PaddingValues(start = hPad, end = hPad, top = 4.dp, bottom = 40.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                SafeTopBar(
                    "Резервная копия",
                    onBack = onBack,
                    subtitle = "Google Drive",
                    actions = {
                        if (state.running) {
                            CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.dp)
                        } else {
                            IconButton(onClick = { withToken { onRefresh(it) } }) {
                                Icon(Icons.Rounded.Refresh, "Обновить")
                            }
                        }
                    },
                )
            }

            item {
                GlassCard(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.Lock, null, tint = MaterialTheme.colorScheme.primary)
                            Spacer(Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    accountEmail?.takeIf { it.isNotBlank() } ?: "Google-аккаунт",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Text(
                                    "Копия лежит в скрытой папке приложения — в «Моём диске» её не видно.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        Spacer(Modifier.height(12.dp))
                        Text(
                            if (state.hasRemote) {
                                buildString {
                                    append("Копия есть на Google Диске")
                                    stamp?.let { append(" · $it") }
                                    state.remoteSecrets?.let { append(" · $it секретов") }
                                }
                            } else {
                                "Копий пока нет"
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        // Видно, с каким аккаунтом ищем копию: если вход выполнен
                        // другим аккаунтом, копия «пропадает» именно поэтому.
                        Text(
                            "Поиск по аккаунту: ${accountEmail?.takeIf { it.isNotBlank() } ?: "локальный режим"}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            item {
                GlassCard(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Автоматическая копия", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                                Text(
                                    "Копия уходит в Drive через несколько секунд после каждого изменения",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Spacer(Modifier.width(10.dp))
                            Switch(checked = autoBackup, onCheckedChange = onAutoBackup)
                        }
                        Spacer(Modifier.height(10.dp))
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.25f),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                autoLine,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(10.dp),
                            )
                        }
                    }
                }
            }

            if (state.phraseRequired) {
                item {
                    GlassCard(modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(16.dp)) {
                            Text("Копия сделана с фразой", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                            Spacer(Modifier.height(6.dp))
                            Text(
                                "Эта копия сохранена более старой версией приложения, где данные шифровались фразой. " +
                                    "Введите ту же фразу, чтобы её прочитать.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Spacer(Modifier.height(12.dp))
                            OutlinedTextField(
                                value = phrase,
                                onValueChange = { phrase = it },
                                label = { Text("Фраза") },
                                singleLine = true,
                                visualTransformation = PasswordVisualTransformation(),
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(16.dp),
                                colors = TextFieldDefaults.colors(
                                    focusedContainerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.3f),
                                    unfocusedContainerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.18f),
                                    focusedIndicatorColor = Color.Transparent,
                                    unfocusedIndicatorColor = Color.Transparent,
                                ),
                            )
                        }
                    }
                }
            }

            item {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(
                        onClick = { withToken { token -> onBackup(token) } },
                        enabled = !state.running,
                        modifier = Modifier.fillMaxWidth().height(52.dp),
                        shape = RoundedCornerShape(16.dp),
                    ) {
                        Icon(Icons.Rounded.CloudUpload, null, Modifier.size(20.dp))
                        Spacer(Modifier.width(10.dp))
                        Text("Сохранить сейчас", fontWeight = FontWeight.SemiBold)
                    }
                    OutlinedButton(
                        onClick = { withToken { token -> onRestore(token, phrase.takeIf { it.isNotBlank() }) } },
                        enabled = !state.running,
                        modifier = Modifier.fillMaxWidth().height(52.dp),
                        shape = RoundedCornerShape(16.dp),
                    ) {
                        Icon(Icons.Rounded.CloudDownload, null, Modifier.size(20.dp))
                        Spacer(Modifier.width(10.dp))
                        Text("Восстановить из Google Drive")
                    }
                    Text(
                        "Восстановление заменяет текущие данные тем, что лежит в копии.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (state.hasPrevious) {
                        OutlinedButton(
                            onClick = { withToken { token -> onRestorePrevious(token) } },
                            enabled = !state.running,
                            modifier = Modifier.fillMaxWidth().height(52.dp),
                            shape = RoundedCornerShape(16.dp),
                        ) {
                            Icon(Icons.Rounded.History, null, Modifier.size(20.dp))
                            Spacer(Modifier.width(10.dp))
                            Text("Вернуть предыдущую версию")
                        }
                        Text(
                            "Копия, которая была до последнего сохранения — на случай, если последнее оказалось лишним.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            item {
                Row {
                    Icon(
                        Icons.Rounded.Info,
                        null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(10.dp))
                    Text(
                        "Ключ шифрования копии хранится в той же скрытой папке на Google Диске, поэтому фразу " +
                            "вводить не нужно — но и копию защищает доступ к вашему Google-аккаунту. " +
                            "Включите двухэтапную аутентификацию в Google и «Вход по биометрии» здесь, в настройках.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            val error = localError ?: state.error
            error?.let {
                item {
                    Surface(
                        color = MaterialTheme.colorScheme.error.copy(alpha = 0.12f),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Row {
                                Icon(Icons.Rounded.ErrorOutline, null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(20.dp))
                                Spacer(Modifier.width(10.dp))
                                Text(it, style = MaterialTheme.typography.bodySmall)
                            }
                            if (DriveErrors.needsApiEnable(it)) {
                                Spacer(Modifier.height(10.dp))
                                OutlinedButton(
                                    onClick = { onOpenLink(DriveErrors.DRIVE_API_URL) },
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(12.dp),
                                ) { Text("Включить Google Drive API") }
                            }
                        }
                    }
                }
            }

            state.message?.let {
                item {
                    Surface(
                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.12f),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            it,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(12.dp),
                        )
                    }
                }
            }
        }
    }
}
