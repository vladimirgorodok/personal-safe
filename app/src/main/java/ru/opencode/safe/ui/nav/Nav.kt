package ru.opencode.safe.ui.nav

import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.snapshots.SnapshotStateList

sealed interface Screen {
    data object Vault : Screen
    data object Analyze : Screen
    data object ImageSearch : Screen
    data object Settings : Screen
    data object Appearance : Screen
    data object AiSettings : Screen
    data object Backup : Screen
    data class CategoryDetail(val categoryId: String) : Screen
    data class CategoryEdit(val categoryId: String?) : Screen
    data class SecretDetail(val secretId: String) : Screen
    data class BrandDetail(val domain: String, val name: String) : Screen
    data object ChangeLog : Screen
    data object SyncConflicts : Screen
}

class Navigator {
    val stack: SnapshotStateList<Screen> = mutableStateListOf(Screen.Vault)
    val current: Screen get() = stack.last()

    fun push(screen: Screen) {
        stack.add(screen)
    }

    fun pop() {
        if (stack.size > 1) stack.removeAt(stack.lastIndex)
    }

    fun popTo(screen: Screen) {
        val index = stack.indexOf(screen)
        if (index >= 0) {
            while (stack.size > index + 1) stack.removeAt(stack.lastIndex)
        }
    }

    fun resetTo(screen: Screen) {
        stack.clear()
        stack.add(screen)
    }

    val canGoBack: Boolean get() = stack.size > 1

    /**
     * Стек экранов в виде строки — чтобы пережить поворот экрана и смену конфигурации.
     *
     * Раньше стек жил в обычной переменной, и при повороте экрана на планшете
     * приложение возвращалось на главный экран, теряя открытую запись.
     */
    fun encode(): String = stack.joinToString("|") { encodeScreen(it) }

    fun decode(value: String) {
        val screens = value.split("|").mapNotNull { decodeScreen(it) }
        if (screens.isEmpty()) return
        stack.clear()
        stack.addAll(screens)
    }

    private fun encodeScreen(screen: Screen): String = when (screen) {
        is Screen.Vault -> "vault"
        is Screen.Analyze -> "analyze"
        is Screen.ImageSearch -> "image"
        is Screen.Settings -> "settings"
        is Screen.Appearance -> "appearance"
        is Screen.AiSettings -> "ai"
        is Screen.Backup -> "backup"
        is Screen.CategoryDetail -> "cat:${screen.categoryId}"
        is Screen.CategoryEdit -> "catedit:${screen.categoryId.orEmpty()}"
        is Screen.SecretDetail -> "secret:${screen.secretId}"
        is Screen.BrandDetail -> "brand:${screen.domain}|${screen.name}"
        is Screen.ChangeLog -> "changelog"
        is Screen.SyncConflicts -> "conflicts"
    }

    private fun decodeScreen(value: String): Screen? = when {
        value == "vault" -> Screen.Vault
        value == "analyze" -> Screen.Analyze
        value == "image" -> Screen.ImageSearch
        value == "settings" -> Screen.Settings
        value == "appearance" -> Screen.Appearance
        value == "ai" -> Screen.AiSettings
        value == "backup" -> Screen.Backup
        value.startsWith("cat:") -> Screen.CategoryDetail(value.removePrefix("cat:"))
        value.startsWith("catedit:") -> {
            val id = value.removePrefix("catedit:")
            Screen.CategoryEdit(id.ifBlank { null })
        }

        value.startsWith("secret:") -> Screen.SecretDetail(value.removePrefix("secret:"))
        value.startsWith("brand:") -> {
            val rest = value.removePrefix("brand:")
            val domain = rest.substringBefore('|')
            val name = rest.substringAfter('|', domain)
            Screen.BrandDetail(domain, name)
        }

        value == "changelog" -> Screen.ChangeLog
        value == "conflicts" -> Screen.SyncConflicts

        else -> null
    }
}
