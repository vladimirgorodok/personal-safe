package ru.opencode.safe.ui.components

import android.graphics.BitmapFactory
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Badge
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.CreditCard
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Pin
import androidx.compose.material.icons.rounded.Verified
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.rounded.VpnKey
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material.icons.automirrored.rounded.Article
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.automirrored.rounded.StickyNote2
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import ru.opencode.safe.data.model.Category
import ru.opencode.safe.data.model.CategoryType
import ru.opencode.safe.data.model.Defaults
import ru.opencode.safe.data.model.SecretLink
import ru.opencode.safe.data.model.UserProfile
import ru.opencode.safe.data.icons.BrandLogos
import ru.opencode.safe.ui.theme.LocalThemeSet
import ru.opencode.safe.ui.theme.LocalUiOpacity
import java.io.File
import kotlin.math.abs

val LocalIconDir = staticCompositionLocalOf<String?> { null }

fun typeIcon(type: CategoryType): ImageVector = when (type) {
    CategoryType.TOKEN -> Icons.Rounded.VpnKey
    CategoryType.PASSWORD -> Icons.Rounded.Lock
    CategoryType.API_KEY -> Icons.Rounded.Code
    CategoryType.ID_CARD -> Icons.Rounded.Badge
    CategoryType.BANK_CARD -> Icons.Rounded.CreditCard
    CategoryType.PASSPORT -> Icons.AutoMirrored.Rounded.MenuBook
    CategoryType.ACCOUNT -> Icons.Rounded.Person
    CategoryType.WIFI -> Icons.Rounded.Wifi
    CategoryType.PIN -> Icons.Rounded.Pin
    CategoryType.LICENSE -> Icons.Rounded.Description
    CategoryType.CERTIFICATE -> Icons.Rounded.Verified
    CategoryType.NOTE -> Icons.AutoMirrored.Rounded.StickyNote2
    CategoryType.OTHER -> Icons.Rounded.Folder
}

fun seedBrush(seed: Long): Brush {
    val hue = (abs(seed) % 360).toFloat()
    val a = Color(android.graphics.Color.HSVToColor(floatArrayOf(hue, 0.62f, 0.92f)))
    val b = Color(android.graphics.Color.HSVToColor(floatArrayOf((hue + 44f) % 360f, 0.78f, 0.62f)))
    return Brush.linearGradient(listOf(a, b))
}

@Composable
fun rememberFileBitmap(path: String?): ImageBitmap? {
    val bitmap = remember { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(path) {
        bitmap.value = withContext(Dispatchers.IO) {
            path?.let { p ->
                val f = File(p)
                if (f.exists()) BitmapFactory.decodeFile(p)?.asImageBitmap() else null
            }
        }
    }
    return bitmap.value
}

@Composable
fun GlassCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    val shape = RoundedCornerShape(24.dp)
    val opacity = LocalUiOpacity.current
    val dark = MaterialTheme.colorScheme.background.luminanceIsDark()
    // Без стеклянных эффектов карточка плотная, с ними — полупрозрачная.
    // На AMOLED (чистый чёрный) полупрозрачная карточка почти не видна,
    // поэтому там она чуть плотнее.
    val baseAlpha = when {
        !opacity.glass -> 1f
        dark -> if (MaterialTheme.colorScheme.background == Color.Black) 0.10f else 0.06f
        else -> 0.75f
    }
    val base = Color.White.copy(alpha = (baseAlpha * opacity.card).coerceIn(0f, 1f))
    Surface(
        modifier = modifier
            .clip(shape)
            .let { if (onClick != null) it.clickable { onClick() } else it }
            .border(1.dp, SafeGlassStrokeColor(), shape),
        color = base,
        shape = shape,
    ) { content() }
}

@Composable
fun SafeGlassStrokeColor(): Color {
    val opacity = LocalUiOpacity.current
    return if (MaterialTheme.colorScheme.background.luminanceIsDark()) {
        Color.White.copy(alpha = (0.14f * opacity.border).coerceIn(0f, 1f))
    } else {
        MaterialTheme.colorScheme.primary.copy(alpha = (0.10f * opacity.border).coerceIn(0f, 1f))
    }
}

private fun Color.luminanceIsDark(): Boolean = (red * 0.299f + green * 0.587f + blue * 0.114f) < 0.5f

@Composable
fun CategoryAvatar(category: Category, size: Dp = 48.dp) {
    val dir = LocalIconDir.current
    // Сгенерированные заглушки — это буквы-инициалы. Вместо них показываем пиктограмму типа:
    // она читается лучше и выглядит аккуратнее. Реальный логотип бренда (logo_*) остаётся.
    val hasRealLogo = category.iconFile?.startsWith(GENERATED_PREFIX) == false
    val path = remember(category.iconFile, dir, hasRealLogo) {
        if (hasRealLogo) category.iconFile?.let { name -> dir?.let { File(it, name).absolutePath } } else null
    }
    val bitmap = rememberFileBitmap(path)
    if (bitmap != null) {
        // Логотип бренда показываем на прозрачном фоне и целиком вписываем в значок:
        // виден только сам логотип, без подложки и обрезки.
        Box(modifier = Modifier.size(size), contentAlignment = Alignment.Center) {
            Image(
                bitmap,
                contentDescription = category.name,
                contentScale = ContentScale.Fit,
                modifier = Modifier.size(size),
            )
        }
    } else {
        val shape = RoundedCornerShape(size * 0.32f)
        Box(
            modifier = Modifier
                .size(size)
                .clip(shape)
                .background(seedBrush(category.colorSeed.takeIf { it != 0L } ?: abs(category.name.hashCode()).toLong())),
            contentAlignment = Alignment.Center,
        ) {
            Icon(typeIcon(category.type), contentDescription = category.name, tint = Color.White, modifier = Modifier.size(size * 0.5f))
        }
    }
}

/**
 * Логотип бренда.
 *
 * Показывается в карточке секрета и в строке списка: по нему сразу видно, чей это
 * ключ, без открытия записи. Знак берётся из локального набора (всегда есть и всегда
 * чёткий), а если бренда в наборе нет — из кэша файлов, найденного в интернете.
 */
@Composable
fun BrandLogoIcon(
    domain: String?,
    name: String?,
    modifier: Modifier = Modifier,
    size: Dp = 40.dp,
    iconFile: String? = null,
) {
    val dir = LocalIconDir.current
    val local = BrandLogos.forDomain(domain)
    val path = remember(iconFile, dir) {
        iconFile?.let { n -> dir?.let { File(it, n).absolutePath } }
    }
    val bitmap = rememberFileBitmap(path)

    when {
        local != null -> {
            val painter = androidx.compose.ui.res.painterResource(local.resId)
            Icon(
                painter = painter,
                contentDescription = name ?: domain,
                modifier = modifier.size(size),
            )
        }

        bitmap != null -> {
            Image(
                bitmap = bitmap,
                contentDescription = name ?: domain,
                contentScale = ContentScale.Fit,
                modifier = modifier.size(size),
            )
        }

        else -> {
            val shape = RoundedCornerShape(size * 0.32f)
            Box(
                modifier = modifier
                    .size(size)
                    .clip(shape)
                    .background(seedBrush(Defaults.seedFor(name ?: domain ?: "?"))),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    initialsOf(name ?: domain ?: "?"),
                    color = Color.White,
                    fontWeight = FontWeight.Bold,
                    style = MaterialTheme.typography.titleMedium,
                )
            }
        }
    }
}

@Composable
fun BrandAvatar(name: String, iconFile: String?, seed: Long, size: Dp = 48.dp) {
    val dir = LocalIconDir.current
    val path = remember(iconFile, dir) {
        iconFile?.let { n -> dir?.let { File(it, n).absolutePath } }
    }
    val bitmap = rememberFileBitmap(path)
    if (bitmap != null) {
        // Прозрачный фон: виден только сам логотип, полностью вписанный в значок.
        Box(modifier = Modifier.size(size), contentAlignment = Alignment.Center) {
            Image(
                bitmap,
                contentDescription = name,
                contentScale = ContentScale.Fit,
                modifier = Modifier.size(size),
            )
        }
    } else {
        val shape = RoundedCornerShape(size * 0.32f)
        Box(
            modifier = Modifier
                .size(size)
                .clip(shape)
                .background(seedBrush(seed)),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                initialsOf(name),
                color = Color.White,
                fontWeight = FontWeight.Bold,
                style = MaterialTheme.typography.titleMedium,
            )
        }
    }
}

fun initialsOf(name: String): String {
    val words = name.trim().split(Regex("[\\s-]+")).filter { it.isNotBlank() }
    return when {
        words.isEmpty() -> "?"
        words.size == 1 -> words[0].take(2).uppercase()
        else -> (words[0].take(1) + words[1].take(1)).uppercase()
    }
}

/** Префикс имён сгенерированных иконок-заглушек (буквы-инициалы). */
private const val GENERATED_PREFIX = "gen_"

/**
 * Аватар пользователя: фото из Google, если оно подгрузилось, иначе — первая буква
 * имени на градиенте темы. Не требует разрешений: картинка грузится по URL из профиля.
 */
@Composable
fun ProfileAvatar(profile: UserProfile?, size: Dp = 40.dp, modifier: Modifier = Modifier) {
    val theme = LocalThemeSet.current
    val bitmap = rememberRemoteBitmap(profile?.avatarUrl)
    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .background(Brush.linearGradient(theme.gradient)),
        contentAlignment = Alignment.Center,
    ) {
        if (bitmap != null) {
            Image(
                bitmap = bitmap,
                contentDescription = profile?.name,
                contentScale = ContentScale.Crop,
                modifier = Modifier.size(size),
            )
        } else {
            val fontSize = with(LocalDensity.current) { (size.value * 0.42f).sp }
            Text(
                profile?.name?.take(1)?.uppercase() ?: "?",
                color = Color.White,
                fontWeight = FontWeight.Bold,
                fontSize = fontSize,
            )
        }
    }
}

@Composable
fun TypeBadge(type: CategoryType) {
    val color = MaterialTheme.colorScheme.primary
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(color.copy(alpha = 0.14f))
            .padding(horizontal = 10.dp, vertical = 4.dp),
    ) {
        Icon(typeIcon(type), null, tint = color, modifier = Modifier.size(15.dp))
        Spacer(Modifier.width(6.dp))
        Text(type.label, style = MaterialTheme.typography.labelMedium, color = color, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text.uppercase(),
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        fontWeight = FontWeight.Bold,
        modifier = modifier.padding(start = 4.dp, bottom = 8.dp),
    )
}

/**
 * Значение секрета. По умолчанию скрыто маской и только для чтения.
 * Кнопка глаза открывает значение и делает поле редактируемым, кнопка копирования
 * доступна всегда и копирует настоящее значение, а не маску.
 */
@Composable
fun SecretValueField(
    value: String,
    revealed: Boolean,
    onRevealedChange: (Boolean) -> Unit,
    onChange: (String) -> Unit,
    onCopy: () -> Unit,
    modifier: Modifier = Modifier,
    label: String = "Значение",
    placeholder: String = "Секрет пуст",
) {
    OutlinedTextField(
        value = if (revealed) value else mask(value),
        onValueChange = { text -> if (revealed) onChange(text) },
        readOnly = !revealed,
        label = { Text(label) },
        placeholder = { Text(placeholder) },
        supportingText = {
            Text(
                if (revealed) "Открыто — можно изменить и скопировать" else "Скрыто. Нажмите на глаз, чтобы показать и скопировать",
                style = MaterialTheme.typography.labelSmall,
            )
        },
        trailingIcon = {
            Row {
                IconButton(onClick = { onRevealedChange(!revealed) }) {
                    Icon(
                        if (revealed) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                        if (revealed) "Скрыть" else "Показать",
                    )
                }
                IconButton(onClick = onCopy) { Icon(Icons.Rounded.ContentCopy, "Копировать") }
            }
        },
        minLines = 1,
        textStyle = MaterialTheme.typography.bodyLarge.copy(fontFamily = FontFamily.Monospace),
        shape = RoundedCornerShape(16.dp),
        colors = TextFieldDefaults.colors(
            focusedContainerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
            unfocusedContainerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.2f),
            focusedIndicatorColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.5f),
            unfocusedIndicatorColor = Color.Transparent,
        ),
        modifier = modifier.fillMaxWidth(),
    )
}

/**
 * Крупный счётчик контурным шрифтом: заливка еле заметна, контур — цветом темы.
 * Используется для числа записей в категории.
 */
@Composable
fun ContourCounter(text: String, modifier: Modifier = Modifier, style: TextStyle? = null) {
    val base = style ?: MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold)
    val density = LocalDensity.current
    val fill = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.22f)
    val stroke = MaterialTheme.colorScheme.primary
    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        Text(text, style = base.copy(color = fill), maxLines = 1)
        Text(
            text,
            style = base.copy(
                color = stroke,
                drawStyle = Stroke(width = with(density) { 1.4.dp.toPx() }, join = StrokeJoin.Round),
            ),
            maxLines = 1,
        )
    }
}

/**
 * Сворачиваемая секция: заголовок всегда виден, содержимое — по нажатию.
 * Нужна там, где настроек много и они мешают: темы, прозрачность, провайдер ИИ.
 */
@Composable
fun CollapsibleSection(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    initiallyExpanded: Boolean = false,
    content: @Composable () -> Unit,
) {
    var expanded by remember { mutableStateOf(initiallyExpanded) }
    GlassCard(modifier = modifier.fillMaxWidth()) {
        Column {
            Row(
                modifier = Modifier.fillMaxWidth().clickable { expanded = !expanded }.padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    if (!subtitle.isNullOrBlank()) {
                        Spacer(Modifier.height(2.dp))
                        Text(
                            subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                Icon(
                    Icons.Rounded.ExpandMore,
                    if (expanded) "Свернуть" else "Развернуть",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.rotate(if (expanded) 180f else 0f),
                )
            }
            AnimatedVisibility(visible = expanded) { Column { content() } }
        }
    }
}

/**
 * Маска секрета для показа в списке.
 *
 * В списке показываем только длину: раньше были видны первые четыре и последние два
 * символа, а для токенов и паролей это уже половина секрета — её мог прочитать
 * человек рядом.
 */
fun mask(value: String): String {
    if (value.isBlank()) return ""
    if (value.length <= 6) return "•".repeat(value.length)
    return "•".repeat(minOf(12, value.length - 2))
}

@Composable
fun DetailExpander(
    title: String,
    text: String,
    links: List<SecretLink>,
    initiallyExpanded: Boolean = false,
    onOpen: (String) -> Unit,
) {
    var expanded by remember { mutableStateOf(initiallyExpanded) }
    val arrow by animateFloatAsState(if (expanded) 180f else 0f, label = "arrow")
    val shape = RoundedCornerShape(20.dp)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.08f))
            .border(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.18f), shape),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { expanded = !expanded }
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.AutoMirrored.Rounded.Article, null, tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(10.dp))
            Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            Text(if (expanded) "Свернуть" else "Подробно", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(6.dp))
            androidx.compose.material3.Icon(
                Icons.Rounded.KeyboardArrowDown,
                null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.androidxRotate(arrow),
            )
        }
        AnimatedVisibility(visible = expanded) {
            Column(modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp)) {
                if (text.isNotBlank()) {
                    Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (links.isNotEmpty()) {
                    Spacer(Modifier.height(12.dp))
                    links.forEach { link ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .clickable { onOpen(link.url) }
                                .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.10f))
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(Icons.AutoMirrored.Rounded.Article, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(10.dp))
                            Column {
                                Text(link.title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(link.url, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                    }
                }
            }
        }
    }
}

private fun Modifier.androidxRotate(degrees: Float): Modifier = this.rotate(degrees)

@Composable
fun EmptyState(icon: ImageVector, title: String, subtitle: String, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier.fillMaxWidth().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Box(
            modifier = Modifier
                .size(72.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(34.dp))
        }
        Spacer(Modifier.height(16.dp))
        Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(6.dp))
        Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
    }
}
