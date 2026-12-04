package ru.opencode.safe.data.sync

import ru.opencode.safe.data.model.Category
import ru.opencode.safe.data.model.Secret

/**
 * Журнал изменений сейфа.
 *
 * Нужен, чтобы было видно, кто и что менял: «секрет добавлен 12 мая на телефоне»,
 * «удалён на планшете 14 мая». Заодно журнал объясняет пользователю, откуда взялась
 * запись после синхронизации с другого устройства.
 */
data class ChangeEntry(
    val id: String,
    val secretId: String?,
    val categoryId: String?,
    val action: Action,
    val title: String,
    val deviceName: String,
    val at: Long,
) {
    enum class Action { ADDED, CHANGED, DELETED, RESTORED }
}

/**
 * Хранилище журнала: он лежит в сейфе и уезжает в копию вместе с данными.
 */
object ChangeLog {

    private const val MAX_ENTRIES = 200

    fun add(
        log: List<ChangeEntry>,
        action: ChangeEntry.Action,
        title: String,
        deviceName: String,
        secretId: String? = null,
        categoryId: String? = null,
    ): List<ChangeEntry> {
        val entry = ChangeEntry(
            id = System.nanoTime().toString(),
            secretId = secretId,
            categoryId = categoryId,
            action = action,
            title = title,
            deviceName = deviceName,
            at = System.currentTimeMillis(),
        )
        return (listOf(entry) + log).take(MAX_ENTRIES)
    }

    /** Изменения, случившиеся после указанного времени, — их показываем при слиянии. */
    fun since(log: List<ChangeEntry>, from: Long): List<ChangeEntry> = log.filter { it.at > from }

    /** Последние записи журнала для экрана. */
    fun recent(log: List<ChangeEntry>, limit: Int = 50): List<ChangeEntry> = log.take(limit)
}
