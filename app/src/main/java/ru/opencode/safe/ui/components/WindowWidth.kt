package ru.opencode.safe.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.widthIn

/**
 * Размер окна в терминах ширины.
 *
 * Приложение работает и на телефоне, и на планшете, поэтому сетка карточек и отступы
 * должны зависеть от ширины окна, а не от размера экрана устройства.
 */
enum class WindowWidth {
    /** Узкий телефон: одна колонка, крупные поля. */
    COMPACT,

    /** Обычный телефон или разделённый экран: две колонки. */
    MEDIUM,

    /** Планшет, развёрнутый телефон: три-четыре колонки. */
    EXPANDED,
    ;

    companion object {
        fun of(width: Dp): WindowWidth = when {
            width < 600.dp -> COMPACT
            width < 840.dp -> MEDIUM
            else -> EXPANDED
        }
    }
}

/**
 * Сколько карточек помещается в ряд.
 *
 * На планшете сетка становится плотнее, поэтому карточки не растягиваются на всю
 * ширину экрана, а остаются удобного размера.
 */
fun WindowWidth.columns(min: Int = 2, max: Int = 4): Int = when (this) {
    WindowWidth.COMPACT -> min
    WindowWidth.MEDIUM -> maxOf(min, 3)
    WindowWidth.EXPANDED -> max
}

/** Максимальная ширина содержимого: на большом экране поля не тянутся во всю ширину. */
fun WindowWidth.contentMaxWidth(): Dp = when (this) {
    WindowWidth.COMPACT -> Dp.Unspecified
    WindowWidth.MEDIUM -> 720.dp
    WindowWidth.EXPANDED -> 960.dp
}

/** Горизонтальные отступы содержимого. */
fun WindowWidth.horizontalPadding(): Dp = when (this) {
    WindowWidth.COMPACT -> 20.dp
    WindowWidth.MEDIUM -> 28.dp
    WindowWidth.EXPANDED -> 36.dp
}

/** Размер карточки-аватара: на планшете знак крупнее. */
fun WindowWidth.avatarScale(): Float = when (this) {
    WindowWidth.COMPACT -> 1f
    WindowWidth.MEDIUM -> 1.15f
    WindowWidth.EXPANDED -> 1.3f
}

/**
 * Ограничивает ширину содержимого.
 *
 * На планшете поля ввода, растянутые на 1000+ dp, читать неудобно: текст далеко
 * уезжает от центра, а строки становятся огромными. Поэтому на широком экране
 * содержимое держится в колонке комфортной ширины и центрируется.
 */
@Composable
fun Modifier.contentWidth(windowWidth: WindowWidth): Modifier {
    val maxWidth = windowWidth.contentMaxWidth()
    if (maxWidth == Dp.Unspecified) return this
    return this.widthIn(max = maxWidth)
}

/**
 * Текущая ширина окна.
 *
 * Считаем по ширине окна приложения: так одинаково работают и свободное окно,
 * и режим двух панелей, где ширина меняется при повороте экрана.
 */
@Composable
fun rememberWindowWidth(): WindowWidth {
    val widthDp = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp
    return remember(widthDp) { WindowWidth.of(widthDp.dp) }
}
