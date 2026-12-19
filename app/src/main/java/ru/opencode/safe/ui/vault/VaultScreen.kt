package ru.opencode.safe.ui.vault

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CallSplit
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Category
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.ImageSearch
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material.icons.rounded.Storefront
import androidx.compose.material.icons.rounded.VpnKey
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import ru.opencode.safe.data.ai.BrandGroup
import ru.opencode.safe.data.ai.BrandGrouper
import ru.opencode.safe.data.model.Category
import ru.opencode.safe.data.model.Defaults
import ru.opencode.safe.data.model.FieldTemplates
import ru.opencode.safe.data.model.Secret
import ru.opencode.safe.data.model.UserProfile
import ru.opencode.safe.ui.BackupState
import ru.opencode.safe.ui.SyncDirection
import ru.opencode.safe.ui.components.BrandAvatar
import ru.opencode.safe.ui.components.BrandLogoIcon
import ru.opencode.safe.ui.components.Appear
import ru.opencode.safe.ui.components.CategoryAvatar
import ru.opencode.safe.ui.components.ContourCounter
import ru.opencode.safe.ui.components.EmptyState
import ru.opencode.safe.ui.components.GlassCard
import ru.opencode.safe.ui.components.ProfileAvatar
import ru.opencode.safe.ui.components.SectionTitle
import ru.opencode.safe.ui.components.mask
import ru.opencode.safe.ui.components.rememberWindowWidth
import ru.opencode.safe.ui.components.columns
import ru.opencode.safe.ui.components.horizontalPadding

@Composable
fun VaultScreen(
    profile: UserProfile?,
    categories: List<Category>,
    secrets: List<Secret>,
    brandIcons: Map<String, String>,
    onOpenSettings: () -> Unit,
    onOpenAnalyze: () -> Unit,
    onOpenImageSearch: () -> Unit,
    onOpenCategory: (String) -> Unit,
    onOpenSecret: (String) -> Unit,
    onOpenBrand: (String, String) -> Unit,
    onCreateCategory: () -> Unit,
    onToggleFavorite: (String) -> Unit,
    onEnsureBrandIcon: (String, String) -> Unit,
    backup: BackupState,
    onRestoreFromCloud: () -> Unit,
    onDismissRestoreOffer: () -> Unit,
    /** Файл сейфа не прочитался — данные на диске целы, но запись заблокирована. */
    vaultDamaged: String? = null,
    onOpenBackup: () -> Unit = {},
    /** Конфликты синхронизации: одну запись изменили на двух устройствах. */
    conflictCount: Int = 0,
    onOpenConflicts: () -> Unit = {},
) {
    var query by remember { mutableStateOf("") }
    var brandMode by remember { mutableStateOf(false) }
    val categoryById = remember(categories) { categories.associateBy { it.id } }
    // Сетка зависит от ширины окна: на планшете карточек в ряд больше.
    val windowWidth = rememberWindowWidth()
    val columns = windowWidth.columns()

    // Свежие записи — сверху. Раньше порядок был случайным, а часть списка вообще
    // не показывалась (первые 60), из-за чего записи выглядели потерянными.
    val sortedSecrets = remember(secrets) { secrets.sortedByDescending { it.updatedAt } }

    val filteredSecrets = remember(sortedSecrets, query) {
        if (query.isBlank()) sortedSecrets
        else sortedSecrets.filter {
            it.title.contains(query, true) || it.value.contains(query, true) ||
                it.description.contains(query, true) || it.tags.any { t -> t.contains(query, true) }
        }
    }
    // Счётчики считаем один раз, а не перебором по всем секретам в каждой карточке.
    val countsByCategory = remember(secrets) { secrets.groupingBy { it.categoryId }.eachCount() }
    // Иконки брендов: домен → файл логотипа (из кэша категорий или общей карты).
    val brandIconFiles = remember(categories, brandIcons) {
        buildMap {
            categories.forEach { cat ->
                cat.brandDomain?.let { d -> cat.iconFile?.let { put(d, it) } }
            }
            putAll(brandIcons)
        }
    }
    val visibleCategories = remember(categories, query, filteredSecrets) {
        if (query.isBlank()) categories
        else categories.filter { cat ->
            cat.name.contains(query, true) || filteredSecrets.any { it.categoryId == cat.id }
        }
    }
    val brandGroups = remember(sortedSecrets, categories, query) {
        val all = BrandGrouper.group(sortedSecrets, categories)
        if (query.isBlank()) all else all.filter { group ->
            group.name.contains(query, true) || group.domain?.contains(query, true) == true
        }
    }

    LaunchedEffect(brandMode, brandGroups) {
        if (brandMode) {
            brandGroups.forEach { group ->
                group.domain?.let { domain ->
                    if (brandIcons[domain] == null) onEnsureBrandIcon(domain, group.name)
                }
            }
        }
    }

    Scaffold(
        containerColor = Color.Transparent,
        floatingActionButton = {
            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                SmallFloatingActionButton(
                    onClick = onCreateCategory,
                    containerColor = MaterialTheme.colorScheme.surfaceVariant,
                    contentColor = MaterialTheme.colorScheme.onSurface,
                ) { Icon(Icons.Rounded.Add, "Новая категория") }
                ExtendedFloatingActionButton(
                    onClick = onOpenAnalyze,
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                    icon = { Icon(Icons.Rounded.AutoAwesome, null) },
                    text = { Text("Анализ") },
                )
            }
        },
    ) { padding ->
        val hPad = windowWidth.horizontalPadding()
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                // На планшете клавиатура часто плавающая: без этого кнопка «Сохранить»
                // уезжает под неё.
                .imePadding(),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(
                start = hPad,
                end = hPad,
                top = 12.dp,
                bottom = 120.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item { Header(profile, secrets.size, categories.size, backup, onOpenSettings, onOpenImageSearch) }
            if (conflictCount > 0) {
                item {
                    ConflictCard(count = conflictCount, onClick = onOpenConflicts)
                }
            }
            vaultDamaged?.let { reason ->
                item {
                    DamagedVaultCard(reason = reason, onOpenBackup = onOpenBackup)
                }
            }
            if (backup.offerRestore) {
                item {
                    RestoreOfferCard(
                        remoteSecrets = backup.remoteSecrets,
                        modified = backup.remoteModified,
                        running = backup.running,
                        error = backup.error,
                        onRestore = onRestoreFromCloud,
                        onDismiss = onDismissRestoreOffer,
                    )
                }
            }
            item { SearchBar(query) { query = it } }

            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = !brandMode,
                        onClick = { brandMode = false },
                        leadingIcon = { Icon(Icons.Rounded.Category, null, Modifier.size(16.dp)) },
                        label = { Text("Категории") },
                    )
                    FilterChip(
                        selected = brandMode,
                        onClick = { brandMode = true },
                        leadingIcon = { Icon(Icons.Rounded.Storefront, null, Modifier.size(16.dp)) },
                        label = { Text("Бренды") },
                    )
                }
            }

            if (!brandMode) {
                if (query.isBlank()) {
                    item { SectionTitle("Категории", Modifier.padding(top = 4.dp)) }
                    itemsIndexed(visibleCategories.chunked(columns)) { index, rowItems ->
                        Appear(index = index) {
                            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
                                rowItems.forEach { category ->
                                    CategoryCard(
                                        category = category,
                                        count = countsByCategory[category.id] ?: 0,
                                        modifier = Modifier.weight(1f),
                                        onClick = { onOpenCategory(category.id) },
                                    )
                                }
                                repeat(columns - rowItems.size) { Spacer(Modifier.weight(1f)) }
                            }
                        }
                    }
                } else {
                    item { SectionTitle("Найдено: ${filteredSecrets.size}", Modifier.padding(top = 4.dp)) }
                }
            } else {
                item { SectionTitle("Бренды: ${brandGroups.size}", Modifier.padding(top = 4.dp)) }
                if (brandGroups.isEmpty()) {
                    item {
                        EmptyState(
                            Icons.Rounded.Storefront,
                            "Бренды не найдены",
                            "Агент распознаёт бренд по формату токена, домену или названию. Добавьте секреты через «Анализ».",
                        )
                    }
                } else {
                    itemsIndexed(brandGroups.chunked(columns)) { index, rowItems ->
                        Appear(index = index) {
                            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
                                rowItems.forEach { group ->
                                    BrandCard(
                                        group = group,
                                        iconFile = group.domain?.let { brandIcons[it] },
                                        modifier = Modifier.weight(1f),
                                        onClick = { onOpenBrand(group.domain ?: group.key, group.name) },
                                    )
                                }
                                repeat(columns - rowItems.size) { Spacer(Modifier.weight(1f)) }
                            }
                        }
                    }
                }
            }

            item {
                SectionTitle(
                    if (query.isBlank()) "Недавние" else "Секреты",
                    Modifier.padding(top = 12.dp),
                )
            }
            if (filteredSecrets.isEmpty()) {
                item {
                    EmptyState(
                        Icons.Rounded.VpnKey,
                        if (secrets.isEmpty()) "Сейф пока пуст" else "Ничего не найдено",
                        if (secrets.isEmpty()) "Нажмите «Анализ» и вставьте токен, пароль или файл — агент разложит всё по категориям."
                        else "Попробуйте другой запрос.",
                    )
                }
            } else {
                itemsIndexed(filteredSecrets, key = { _, secret -> secret.id }) { index, secret ->
                    Appear(index = index) {
                        SecretRow(
                            secret = secret,
                            category = categoryById[secret.categoryId],
                            brandIconFile = brandIconFiles[secret.brandDomain ?: categoryById[secret.categoryId]?.brandDomain],
                            onClick = { onOpenSecret(secret.id) },
                            onToggleFavorite = { onToggleFavorite(secret.id) },
                        )
                    }
                }
            }
        }
    }
}

/**
 * Конфликт синхронизации: одну запись изменили на двух устройствах одновременно.
 * Выбрать автоматически нельзя — не потеряв чужую правку, поэтому решает пользователь.
 */
@Composable
private fun ConflictCard(count: Int, onClick: () -> Unit) {
    GlassCard(modifier = Modifier.fillMaxWidth(), onClick = onClick) {
        Row(
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                Icons.Rounded.CallSplit,
                null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp),
            )
            Spacer(Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    "Конфликты синхронизации: $count",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    "Одну запись изменили на двух устройствах — выберите, какую версию оставить",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Icon(Icons.Rounded.ChevronRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/**
 * Сейф на устройстве не прочитался. Данные на диске не тронуты — приложение намеренно
 * не перезаписывает файл, пока пользователь не восстановит копию из Google Drive.
 */
@Composable
private fun DamagedVaultCard(reason: String, onOpenBackup: () -> Unit) {    GlassCard(modifier = Modifier.fillMaxWidth()) {
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Rounded.Warning,
                    null,
                    tint = MaterialTheme.colorScheme.error,
                    modifier = Modifier.size(20.dp),
                )
                Spacer(Modifier.width(10.dp))
                Text(
                    "Сейф на этом устройстве не открылся",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            Spacer(Modifier.height(8.dp))
            Text(
                "Файл сейфа не удалось прочитать: $reason. Мы его не перезаписали — данные на " +
                    "устройстве целы. Восстановите их из резервной копии в Google Drive.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(12.dp))
            FilledTonalButton(onClick = onOpenBackup) {
                Icon(Icons.Rounded.CloudDownload, null, Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Резервная копия")
            }
        }
    }
}

@Composable
private fun RestoreOfferCard(
    remoteSecrets: Int?,
    modified: String?,
    running: Boolean,
    error: String?,
    onRestore: () -> Unit,
    onDismiss: () -> Unit,
) {
    GlassCard(modifier = Modifier.fillMaxWidth()) {
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Rounded.CloudDownload,
                    null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp),
                )
                Spacer(Modifier.width(10.dp))
                Text(
                    "В Google Drive копия полнее",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            Spacer(Modifier.height(8.dp))
            Text(
                buildString {
                    append("В облаке ")
                    append(remoteSecrets?.let { "$it секретов" } ?: "резервная копия")
                    modified?.take(16)?.let { append(" · ${it.replace('T', ' ')}") }
                    append(". Загрузить её в сейф на этом устройстве?")
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (error != null) {
                Spacer(Modifier.height(8.dp))
                Text(error, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            }
            Spacer(Modifier.height(12.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                FilledTonalButton(onClick = onRestore, enabled = !running) {
                    if (running) {
                        CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(8.dp))
                    }
                    Text("Загрузить")
                }
                Spacer(Modifier.width(8.dp))
                TextButton(onClick = onDismiss) { Text("Позже") }
            }
        }
    }
}

@Composable
private fun Header(
    profile: UserProfile?,
    secretCount: Int,
    categoryCount: Int,
    backup: BackupState,
    onOpenSettings: () -> Unit,
    onOpenImageSearch: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text("Мой сейф", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(4.dp))
            Text(
                "$secretCount секретов · $categoryCount категорий",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            SyncIndicator(backup)
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onOpenImageSearch) { Icon(Icons.Rounded.ImageSearch, "Поиск по изображению") }
            ProfileAvatar(profile, 40.dp)
            Spacer(Modifier.width(4.dp))
            IconButton(onClick = onOpenSettings) { Icon(Icons.Rounded.Settings, "Настройки") }
        }
    }
}

/** Идикатор обмена с облаком: идёт загрузка/выгрузка, ошибка или время последней синхронизации. */
@Composable
private fun SyncIndicator(backup: BackupState) {
    val label: String
    val icon: @Composable () -> Unit
    val tint: Color
    when {
        backup.syncing -> {
            label = when (backup.syncDirection) {
                SyncDirection.UP -> "Выгрузка в облако…"
                SyncDirection.DOWN -> "Загрузка из облака…"
                null -> "Обмен с облаком…"
            }
            icon = { CircularProgressIndicator(Modifier.size(12.dp), strokeWidth = 2.dp) }
            tint = MaterialTheme.colorScheme.primary
        }
        backup.error != null -> {
            label = "Ошибка синхронизации"
            icon = { Icon(Icons.Rounded.Warning, null, Modifier.size(13.dp)) }
            tint = MaterialTheme.colorScheme.error
        }
        backup.lastSyncAt != null -> {
            label = "Синхронизировано в ${backup.lastSyncAt}"
            icon = { Icon(Icons.Rounded.CloudDone, null, Modifier.size(13.dp)) }
            tint = MaterialTheme.colorScheme.primary
        }
        backup.autoActive -> {
            label = "Автокопия включена"
            icon = { Icon(Icons.Rounded.CloudDone, null, Modifier.size(13.dp)) }
            tint = MaterialTheme.colorScheme.onSurfaceVariant
        }
        else -> return
    }
    Spacer(Modifier.height(3.dp))
    Row(verticalAlignment = Alignment.CenterVertically) {
        icon()
        Spacer(Modifier.width(4.dp))
        Text(label, style = MaterialTheme.typography.labelSmall, color = tint, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun SearchBar(query: String, onQuery: (String) -> Unit) {
    OutlinedTextField(
        value = query,
        onValueChange = onQuery,
        modifier = Modifier.fillMaxWidth(),
        placeholder = { Text("Поиск по названию, значению, тегам") },
        leadingIcon = { Icon(Icons.Rounded.Search, null) },
        trailingIcon = {
            if (query.isNotEmpty()) {
                IconButton(onClick = { onQuery("") }) { Icon(Icons.Rounded.Close, "Очистить") }
            }
        },
        singleLine = true,
        shape = RoundedCornerShape(18.dp),
        colors = TextFieldDefaults.colors(
            focusedContainerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
            unfocusedContainerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.28f),
            focusedIndicatorColor = Color.Transparent,
            unfocusedIndicatorColor = Color.Transparent,
        ),
    )
}

@Composable
private fun CategoryCard(category: Category, count: Int, modifier: Modifier = Modifier, onClick: () -> Unit) {
    GlassCard(modifier = modifier, onClick = onClick) {
        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CategoryAvatar(category, 40.dp)
                Spacer(Modifier.width(10.dp))
                ContourCounter("$count")
            }
            Spacer(Modifier.height(6.dp))
            Text(
                category.name,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun BrandCard(group: BrandGroup, iconFile: String?, modifier: Modifier = Modifier, onClick: () -> Unit) {
    GlassCard(modifier = modifier, onClick = onClick) {
        Column(modifier = Modifier.padding(14.dp)) {
            BrandAvatar(group.name, iconFile, Defaults.seedFor(group.name), 44.dp)
            Spacer(Modifier.height(10.dp))
            Text(group.name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(2.dp))
            Text(
                "${group.secrets.size} секретов${group.domain?.let { " · $it" } ?: ""}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun SecretRow(
    secret: Secret,
    category: Category?,
    brandIconFile: String?,
    onClick: () -> Unit,
    onToggleFavorite: () -> Unit,
) {
    // Логотип бренда важнее иконки категории: по нему сразу видно, чей это ключ.
    val brandDomain = secret.brandDomain?.takeIf { it.isNotBlank() }
        ?: category?.brandDomain?.takeIf { it.isNotBlank() }
    val brandName = brandDomain?.let { ru.opencode.safe.data.ai.BrandCatalog.byDomain(it)?.name }

    GlassCard(modifier = Modifier.fillMaxWidth(), onClick = onClick) {
        Row(modifier = Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            if (brandDomain != null) {
                BrandLogoIcon(
                    domain = brandDomain,
                    name = brandName,
                    size = 42.dp,
                    iconFile = brandIconFile,
                )
            } else if (category != null) {
                CategoryAvatar(category, 42.dp)
            } else {
                Box(
                    modifier = Modifier.size(42.dp).clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.primary.copy(alpha = 0.15f)),
                    contentAlignment = Alignment.Center,
                ) { Icon(Icons.Rounded.VpnKey, null, tint = MaterialTheme.colorScheme.primary) }
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(secret.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(2.dp))
                Text(
                    mask(secret.value).ifBlank { secret.description },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                FieldTemplates.filledSummary(secret.fields)?.let { hint ->
                    Spacer(Modifier.height(4.dp))
                    Text(
                        hint,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
            IconButton(onClick = onToggleFavorite) {
                Icon(
                    if (secret.isFavorite) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                    "В избранное",
                    tint = if (secret.isFavorite) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
