package ru.opencode.safe.data.backup

/**
 * Защита от затирания резервной копии.
 *
 * Автоматическая копия уходит в Google Drive после каждого изменения и **перезаписывает**
 * удалённый файл. Если открыть приложение на новом устройстве, локальный сейф почти пуст,
 * и такое затирание уничтожило бы хорошую копию. Поэтому правило простое: не перезаписываем
 * копию, в которой секретов больше, чем у нас сейчас.
 */
object BackupSafety {

    /**
     * Что известно об удалённой копии.
     *
     * Различать «пусто» и «не удалось прочитать» обязательно: раньше ошибка расшифровки
     * считалась нулевым числом секретов, и хорошая копия молча затиралась.
     */
    sealed interface RemoteState {
        /** Копии нет. */
        data object Absent : RemoteState

        /** Копия прочитана: известно, сколько в ней секретов. */
        data class Known(val secrets: Int) : RemoteState

        /** Копия есть, но прочитать её не удалось — состояние неизвестно. */
        data class Unreadable(val reason: String) : RemoteState
    }

    fun safeToOverwrite(localSecrets: Int, remoteSecrets: Int): Boolean = remoteSecrets <= localSecrets

    /**
     * Можно ли перезаписать удалённую копию.
     *
     * Если копию не удалось прочитать, перезаписывать её нельзя: неизвестно, что там
     * лежит, а потерять данные молча недопустимо.
     */
    fun safeToOverwrite(localSecrets: Int, remote: RemoteState): Boolean = when (remote) {
        is RemoteState.Absent -> true
        is RemoteState.Known -> safeToOverwrite(localSecrets, remote.secrets)
        is RemoteState.Unreadable -> false
    }

    /** Что делать при запуске, если в Google Drive уже лежит копия. */
    enum class StartupAction {
        /** Новая установка: локальный сейф ещё не создавался — поднимаем копию молча. */
        RESTORE,

        /** Локально данные есть, но копия полнее: молча не затираем, предлагаем кнопку. */
        OFFER,

        /** Копия не полнее локальной — ничего не делаем. */
        NONE,
    }

    /**
     * Решение по копии в Drive на старте.
     *
     * Молча восстанавливаем только на **чистой установке** (файла сейфа на устройстве ещё не было
     * и секретов нет) — тогда терять нечего. Во всех остальных случаях, когда копия полнее
     * локальных данных, спрашиваем: пользователь мог намеренно удалить записи, и автоматическая
     * загрузка вернула бы их обратно.
     */
    fun startupAction(freshInstall: Boolean, localSecrets: Int, remoteSecrets: Int): StartupAction = when {
        remoteSecrets <= 0 -> StartupAction.NONE
        freshInstall && localSecrets == 0 -> StartupAction.RESTORE
        remoteSecrets > localSecrets -> StartupAction.OFFER
        else -> StartupAction.NONE
    }

    /**
     * Решение по копии, состояние которой неизвестно: показать предложение в любом случае,
     * когда копия вообще есть — пусть решение принимает пользователь.
     */
    fun startupAction(freshInstall: Boolean, localSecrets: Int, remote: RemoteState): StartupAction = when (remote) {
        is RemoteState.Absent -> StartupAction.NONE
        is RemoteState.Unreadable -> StartupAction.OFFER
        is RemoteState.Known -> startupAction(freshInstall, localSecrets, remote.secrets)
    }
}
