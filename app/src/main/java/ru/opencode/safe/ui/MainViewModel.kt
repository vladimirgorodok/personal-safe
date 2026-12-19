package ru.opencode.safe.ui

import android.app.Activity
import android.app.Application
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONObject
import ru.opencode.safe.SafeApp
import ru.opencode.safe.data.ai.AgentInput
import ru.opencode.safe.data.ai.AgentResult
import ru.opencode.safe.data.ai.AgentSource
import ru.opencode.safe.data.ai.AiProviders
import ru.opencode.safe.data.ai.AnalysisDraft
import ru.opencode.safe.data.ai.AnalysisDraftMerger
import ru.opencode.safe.data.ai.BrandCatalog
import ru.opencode.safe.data.ai.Heuristics
import ru.opencode.safe.data.backup.BackupCrypto
import ru.opencode.safe.data.backup.BackupSafety
import ru.opencode.safe.data.backup.DriveBackupClient
import ru.opencode.safe.data.model.AiConfig
import ru.opencode.safe.data.model.Category
import ru.opencode.safe.data.model.CategoryType
import ru.opencode.safe.data.model.Defaults
import ru.opencode.safe.data.model.FieldTemplates
import ru.opencode.safe.data.model.Secret
import ru.opencode.safe.data.model.SecretField
import ru.opencode.safe.data.model.SecretLink
import ru.opencode.safe.data.model.UserProfile
import ru.opencode.safe.data.model.VaultData
import ru.opencode.safe.data.settings.DarkMode
import ru.opencode.safe.data.settings.DisplaySettings
import ru.opencode.safe.data.store.VaultStore
import ru.opencode.safe.data.sync.ChangeEntry
import ru.opencode.safe.data.sync.ChangeLog
import ru.opencode.safe.data.sync.VaultMerger
import ru.opencode.safe.ui.drive.DriveAuth
import java.text.SimpleDateFormat
import java.util.Locale
import javax.crypto.AEADBadTagException

/** Задержка перед автоматической копией: ждём, пока пользователь закончит правку. */
private const val AUTO_BACKUP_DELAY_MS = 8_000L

/** Через сколько после копирования очищаем буфер обмена. */
private const val CLIPBOARD_CLEAR_DELAY_MS = 60_000L

/** Как часто проверять копию в Drive на предмет изменений с другого устройства. */
private const val SYNC_INTERVAL_MS = 5 * 60 * 1000L

enum class Phase { SPLASH, AUTH, READY }

data class UiState(
    val phase: Phase = Phase.SPLASH,
    val profile: UserProfile? = null,
    val categories: List<Category> = emptyList(),
    val secrets: List<Secret> = emptyList(),
    val ai: AiConfig = AiConfig(),
    val display: DisplaySettings = DisplaySettings(),
    val brandIcons: Map<String, String> = emptyMap(),
    /** Журнал изменений: кто и что менял. */
    val changes: List<ru.opencode.safe.data.sync.ChangeEntry> = emptyList(),
    val toast: String? = null,
    val authError: String? = null,
    val authLoading: Boolean = false,
    /** Служебные флаги запуска: пока настройки и сейф не загружены, вход ещё не решаем показывать. */
    val splashDone: Boolean = false,
    val vaultLoaded: Boolean = false,
    val settingsLoaded: Boolean = false,
    /**
     * Файл сейфа есть, но прочитать его не удалось. Данные на диске не тронуты —
     * приложение не должно их перезаписывать, пока пользователь не восстановит копию.
     */
    val vaultDamaged: String? = null,
)

data class AnalyzeState(
    val input: String = "",
    val images: List<ByteArray> = emptyList(),
    val attachmentName: String? = null,
    val imageUrl: String? = null,
    val running: Boolean = false,
    val status: String? = null,
    val result: AgentResult? = null,
    val error: String? = null,
)

data class ImageSearchState(
    val running: Boolean = false,
    val result: AgentResult? = null,
    val matches: List<String> = emptyList(),
    val error: String? = null,
)

/** Что сейчас делает обмен с облаком — показываем индикатором на главном экране. */
enum class SyncDirection { UP, DOWN }

/** Состояние резервной копии в Google Drive. */
data class BackupState(
    val running: Boolean = false,
    /** Идёт выгрузка или загрузка прямо сейчас. */
    val syncing: Boolean = false,
    val syncDirection: SyncDirection? = null,
    /** Во сколько последний раз обменялись с облаком (для индикатора «синхронизировано»). */
    val lastSyncAt: String? = null,
    val message: String? = null,
    val error: String? = null,
    val hasRemote: Boolean = false,
    val remoteModified: String? = null,
    /** Сколько секретов в копии на Google Drive (null — копии нет или она не читается). */
    val remoteSecrets: Int? = null,
    /** Копия полнее локальных данных — предлагаем загрузить её одной кнопкой. */
    val offerRestore: Boolean = false,
    /** Доступ к Drive получен — автоматическая копия после изменений работает. */
    val autoActive: Boolean = false,
    /** Время последней автоматической копии. */
    val autoSavedAt: String? = null,
    /** Копия сделана старой версией (с фразой) — для восстановления нужна фраза. */
    val phraseRequired: Boolean = false,
    /** Есть предыдущая версия копии — можно откатить последнее сохранение. */
    val hasPrevious: Boolean = false,
)

class MainViewModel(app: Application) : AndroidViewModel(app) {

    private val container = (app as SafeApp).container

    private var data: VaultData = VaultData()

    private val _state = MutableStateFlow(UiState())
    val state: StateFlow<UiState> = _state.asStateFlow()

    private val _analyze = MutableStateFlow(AnalyzeState())
    val analyze: StateFlow<AnalyzeState> = _analyze.asStateFlow()

    private val _imageSearch = MutableStateFlow(ImageSearchState())
    val imageSearch: StateFlow<ImageSearchState> = _imageSearch.asStateFlow()

    private val _backup = MutableStateFlow(BackupState())
    val backup: StateFlow<BackupState> = _backup.asStateFlow()

    private val drive = DriveBackupClient(container.http)

    /** Ключ шифрования копии, полученный из Google Drive в этой сессии. */
    private var driveKey: ByteArray? = null

    /** Проверяли ли уже в этой сессии, что удалённую копию не затрём. */
    private var guardChecked = false

    /** Пробовали ли уже получить доступ к Drive без окон. */
    private var drivePrimed = false

    /** На этом устройстве сейфа ещё не было: чистая установка (можно поднять копию молча). */
    private var freshInstall = false

    private var autoBackupJob: Job? = null

    /** Есть локальные изменения, которые ещё не уехали в Drive. */
    @Volatile
    private var needsRemoteBackup: Boolean = false

    /** Фоновая синхронизация: подтягивание изменений с другого устройства. */
    private var syncJob: Job? = null

    /** Когда последний раз подтягивали копию из Drive (чтобы не дёргать слишком часто). */
    @Volatile
    private var lastSyncPullAt: Long = 0L

    /** Какую копию в Drive мы уже видели — чтобы не сливать одно и то же. */
    private var lastSeenRemoteId: String? = null
    private var lastSeenRemoteTime: String? = null

    private val brandIconRequests = mutableSetOf<String>()

    init {
        viewModelScope.launch {
            container.settings.settings.collect { display ->
                _state.update { it.copy(display = display, settingsLoaded = true) }
                resolveStartPhase()
            }
        }
        loadVault()
    }

    private fun loadVault() {
        viewModelScope.launch(Dispatchers.IO) {
            // Смотрим до первого сохранения: иначе сейф создастся и «чистую установку» уже не отличить.
            val hadVault = container.vault.exists()
            when (val result = container.vault.load()) {
                is VaultStore.LoadResult.Damaged -> {
                    // Файл есть, но прочитать его не удалось. Перезаписывать его нельзя:
                    // подставив пустой сейф, мы стёрли бы исходные данные. Показываем,
                    // что сейф не открылся, и предлагаем восстановить копию из Drive.
                    withContext(Dispatchers.Main) {
                        data = VaultData()
                        publish()
                        _state.update {
                            it.copy(vaultLoaded = true, vaultDamaged = result.reason)
                        }
                        resolveStartPhase()
                    }
                }

                is VaultStore.LoadResult.Absent -> {
                    val seeded = VaultData(categories = Defaults.defaultCategories())
                    withContext(Dispatchers.Main) {
                        freshInstall = !hadVault
                        data = seeded
                        persist()
                        publish()
                        seeded.categories.forEach { ensureIconFor(it.id) }
                        _state.update { it.copy(vaultLoaded = true) }
                        resolveStartPhase()
                    }
                }

                is VaultStore.LoadResult.Loaded -> {
                    val loaded = result.data
                    val seeded = if (loaded.categories.isEmpty()) {
                        loaded.copy(categories = Defaults.defaultCategories())
                    } else loaded
                    withContext(Dispatchers.Main) {
                        freshInstall = !hadVault
                        data = seeded
                        if (loaded.categories.isEmpty()) persist()
                        publish()
                        seeded.categories.forEach { ensureIconFor(it.id) }
                        _state.update { it.copy(vaultLoaded = true) }
                        resolveStartPhase()
                    }
                }
            }
        }
    }

    /**
     * Сохраняет сейф на диск.
     *
     * Если файл сейфа не удалось прочитать при запуске, его нельзя перезаписывать:
     * подставив пустой сейф, мы стёрли бы исходные данные. В этом состоянии запись
     * запрещена до восстановления из копии — иначе данные просто потерялись бы.
     */
    private fun persist(force: Boolean = false) {
        if (!force && _state.value.vaultDamaged != null) return
        val snapshot = data
        viewModelScope.launch(Dispatchers.IO) { container.vault.save(snapshot) }
        scheduleAutoBackup()
    }

    /**
     * Изменение сейфа: увеличиваем ревизию и пишем в журнал.
     *
     * Ревизия и время изменения записи нужны для слияния копий: по ним видно,
     * какая версия newer, а журнал объясняет пользователю, откуда взялись записи.
     */
    private fun mutate(block: (VaultData) -> VaultData) {
        data = block(data).copy(revision = data.revision + 1)
        publish()
        persist()
    }

    /** Запись в журнал изменений. */
    private fun logChange(
        action: ChangeEntry.Action,
        title: String,
        secretId: String? = null,
        categoryId: String? = null,
    ) {
        data = data.copy(
            changes = ChangeLog.add(
                data.changes,
                action = action,
                title = title,
                deviceName = deviceLabel(),
                secretId = secretId,
                categoryId = categoryId,
            ),
        )
    }

    /** Понятное имя устройства: модель и, если известно, аккаунт. */
    private fun deviceLabel(): String {
        val model = android.os.Build.MODEL?.takeIf { it.isNotBlank() } ?: "Устройство"
        val profile = data.profile
        val account = profile?.email?.takeIf { it.isNotBlank() && !profile.isDemo }
        return if (account != null) "$model · $account" else model
    }

    private fun publish() {
        _state.update {
            it.copy(
                categories = data.categories,
                secrets = data.secrets,
                ai = data.ai,
                profile = data.profile,
                brandIcons = data.brandIcons,
                changes = data.changes,
            )
        }
    }

    // ---------------- Заставка и вход ----------------

    fun onSplashFinished() {
        _state.update { it.copy(splashDone = true) }
        resolveStartPhase()
    }

    /**
     * Показывает экран входа только если профиля нет или «Запомнить вход» выключено.
     * Ждём загрузки настроек и сейфа, иначе решение пришлось бы принимать по умолчанию.
     */
    private fun resolveStartPhase() {
        val s = _state.value
        if (!s.splashDone || !s.vaultLoaded || !s.settingsLoaded) return
        val next = SessionPolicy.startPhase(s.profile != null, s.display.rememberSignIn)
        if (s.phase != next) _state.update { it.copy(phase = next) }
        if (next == Phase.READY) primeDrive()
    }

    /**
     * Один раз за сессию тихо проверяем доступ к Drive. Если разрешение уже выдано, это
     * происходит без единого окна — и дальше автоматическая копия работает сама.
     */
    private fun primeDrive() {
        if (drivePrimed) return
        val profile = data.profile ?: return
        if (profile.isDemo) return
        drivePrimed = true
        viewModelScope.launch {
            val token = driveToken()
            _backup.update { it.copy(autoActive = token != null) }
            if (token != null) {
                checkRemoteAtStart(token)
                startSyncLoop(token)
            }
        }
    }

    /**
     * Фоновая подтягивание изменений с другого устройства.
     *
     * Раньше изменения подтягивались только при запуске приложения: если оно
     * висело открытым сутки, правки с планшета были не видны. Теперь копия
     * проверяется регулярно и сливается, не затирая локальные правки.
     */
    private fun startSyncLoop(token: String) {
        syncJob?.cancel()
        syncJob = viewModelScope.launch {
            while (isActive) {
                delay(SYNC_INTERVAL_MS)
                // Только когда приложение на экране и в покое — иначе мешает работе.
                if (_state.value.phase != Phase.READY) continue
                runCatching { pullAndMerge(token) }
            }
        }
    }

    /** Приложение вернулось на экран: подтягиваем чужие изменения сразу. */
    fun onAppForeground() {
        if (_state.value.phase != Phase.READY) return
        viewModelScope.launch {
            val token = driveToken() ?: return@launch
            // Не дёргаем Drive чаще чем раз в 15 секунд.
            val now = System.currentTimeMillis()
            if (now - lastSyncPullAt < 15_000L) return@launch
            lastSyncPullAt = now
            runCatching { pullAndMerge(token) }
        }
    }

    /**
     * Приложение ушло с экрана или закрывается: выгружаем локальные изменения сразу,
     * не ждём отложенный таймер автокопии.
     */
    fun onAppBackground() {
        flushPendingBackup()
    }

    /** Немедленно отправляет копию, если есть несохранённые в Drive изменения. */
    fun flushPendingBackup() {
        if (!needsRemoteBackup) return
        val profile = data.profile ?: return
        if (profile.isDemo) return
        if (data.secrets.isEmpty()) return
        if (!_state.value.display.autoBackup) return
        autoBackupJob?.cancel()
        autoBackupJob = viewModelScope.launch {
            autoBackupNow()
        }
    }

    /** Тихо забирает копию из Drive и сливает её с локальным сейфом. */
    private suspend fun pullAndMerge(token: String) {
        val remote = runCatching { drive.findBackupAny(token, accountKey()) }.getOrNull() ?: return
        // Копия не менялась с прошлого раза — слиять нечего.
        val known = lastSeenRemoteId
        if (known != null && known == remote.id && remote.modifiedTime == lastSeenRemoteTime) {
            lastSyncPullAt = System.currentTimeMillis()
            return
        }
        lastSeenRemoteId = remote.id
        lastSeenRemoteTime = remote.modifiedTime
        lastSyncPullAt = System.currentTimeMillis()

        syncStarted(SyncDirection.DOWN)
        try {
            val blob = runCatching { drive.download(token, remote.id) }.getOrNull() ?: return
            if (BackupCrypto.isPassphraseBackup(blob)) return
            // Перебираем известные ключи: копия могла быть зашифрована прежним.
            val restored = decryptVault(blob, token) ?: return

            val merged = mergeWith(restored) ?: return
            val (total, incoming, conflicts) = merged
            // Настройки ИИ тоже могли обновиться — тогда слияние нужно применить,
            // даже если секретов не прибавилось.
            val aiChanged = restored.aiUpdatedAt > data.aiUpdatedAt
            if (incoming == 0 && conflicts == 0 && !aiChanged) {
                syncFinished(ok = true)
                return
            }
            applyMerged(merged)
            syncFinished(ok = true)
        } finally {
            // Если вышли раньше через return — индикатор всё равно должен погаснуть.
            _backup.update { if (it.syncing) it.copy(syncing = false, syncDirection = null) else it }
        }
    }

    private fun syncStarted(direction: SyncDirection) {
        _backup.update { it.copy(syncing = true, syncDirection = direction) }
    }

    private fun syncFinished(ok: Boolean, stamp: String? = null) {
        _backup.update {
            it.copy(
                syncing = false,
                syncDirection = null,
                lastSyncAt = if (ok) stamp ?: nowClock() else it.lastSyncAt,
            )
        }
    }

    private fun nowClock(): String = SimpleDateFormat("HH:mm", Locale.getDefault()).format(java.util.Date())

    /**
     * Проверяет копию в Drive при запуске.
     *
     * На чистой установке (локальный сейф ещё не создавался) сразу поднимает её.
     * Если данные уже есть, сравниваем их с копией и **сливаем**: правки на телефоне
     * и на планшете не должны затирать друг друга.
     */
    private suspend fun checkRemoteAtStart(token: String) {
        val remote = runCatching { drive.findBackupAny(token, accountKey()) }.getOrNull() ?: return
        val blob = runCatching { drive.download(token, remote.id) }.getOrNull() ?: return
        // Копия старого формата: её не расшифровать без фразы, разбирается на экране резервной копии.
        if (BackupCrypto.isPassphraseBackup(blob)) {
            _backup.update {
                it.copy(hasRemote = true, remoteModified = remote.modifiedTime, remoteSecrets = null)
            }
            return
        }
        val restored = decryptVault(blob, token)

        if (restored == null) {
            // Копию не прочитать — состояние неизвестно. Считать её «пустой» нельзя:
            // тогда хорошая копия была бы затёрта. Показываем предложение разобраться.
            _backup.update {
                it.copy(
                    hasRemote = true,
                    remoteModified = remote.modifiedTime,
                    remoteSecrets = null,
                    error = "Копию в Google Drive не удалось прочитать — возможно, она повреждена. " +
                        "Автоматически её не перезаписываем.",
                )
            }
            _backup.update { it.copy(offerRestore = true) }
            return
        }

        val localSecrets = data.secrets.size
        val remoteSecrets = restored.secrets.size
        _backup.update {
            it.copy(
                hasRemote = true,
                remoteModified = remote.modifiedTime,
                remoteSecrets = remoteSecrets,
                error = null,
                lastSyncAt = formatRemoteTime(remote.modifiedTime)?.takeLast(5),
            )
        }

        // Чистая установка: копию поднимаем целиком — терять нечего.
        if (freshInstall && localSecrets == 0) {
            applyRestore(restored, remote.modifiedTime, toast = "Загружено из Google Drive: $remoteSecrets секретов")
            return
        }

        // Иначе — слияние: свои записи остаются, чужие добавляются, удалённые не воскресают.
        val merged = mergeWith(restored)
        if (merged == null) return
        if (merged.first == localSecrets && merged.second == remoteSecrets && merged.third == 0) {
            // Ничего нового — молча.
            return
        }
        applyMerged(merged)
    }

    /**
     * Сливает локальный сейф с копией из Drive.
     *
     * Возвращает тройку: сколько секретов осталось, сколько пришло, сколько конфликтов.
     */
    private fun mergeWith(remote: VaultData): Triple<Int, Int, Int>? {
        // Идентификатор устройства создаётся один раз и сохраняется в сейфе,
        // иначе каждое слияние считало бы устройство новым.
        if (data.deviceId.isBlank()) {
            data = data.copy(deviceId = VaultMerger.newDeviceId())
        }
        val localSnapshot = VaultMerger.snapshotOf(
            data,
            deviceId = data.deviceId,
            revision = data.revision,
            deletedCategories = data.deletedCategories,
        )
        val remoteSnapshot = VaultMerger.snapshotOf(
            remote,
            deviceId = remote.deviceId,
            revision = remote.revision,
            deletedCategories = remote.deletedCategories,
        )
        val result = VaultMerger.merge(localSnapshot, remoteSnapshot)
        val before = data.secrets.size
        val applied = VaultMerger.apply(data, result)
        val incoming = applied.secrets.size - before
        // Результат слияния сохраняем: он нужен и для применения, и для разрешения
        // конфликтов (пользователь выбирает версию — применяем заново).
        pendingMergeResult = result
        pendingConflicts = result.conflicts
        return Triple(applied.secrets.size, incoming, result.conflicts.size)
    }

    /** Применяет результат слияния и показывает, что изменилось. */
    private fun applyMerged(merged: Triple<Int, Int, Int>) {
        val (total, incoming, conflicts) = merged
        val result = pendingMergeResult ?: return
        val aiBefore = data.ai
        data = VaultMerger.apply(data, result)
        data = data.copy(revision = data.revision + 1)
        val aiReceived = data.ai != aiBefore
        if (incoming > 0) {
            logChange(
                action = ChangeEntry.Action.RESTORED,
                title = "Синхронизация: $incoming записей с другого устройства",
            )
        }
        if (aiReceived) {
            logChange(
                action = ChangeEntry.Action.CHANGED,
                title = "Настройки ИИ получены с другого устройства",
            )
        }
        publish()
        persist(force = true)
        val parts = buildList {
            if (incoming > 0) add("добавлено $incoming")
            if (conflicts > 0) add("конфликтов: $conflicts")
            if (aiReceived) add("настройки ИИ")
        }
        _state.update {
            it.copy(
                toast = if (parts.isEmpty()) null else {
                    "Сейф обновлён с другого устройства (${parts.joinToString(", ")})"
                },
            )
        }
    }

    private var pendingMergeResult: VaultMerger.MergeResult? = null
    private var pendingConflicts: List<VaultMerger.Conflict> = emptyList()

    /** Конфликты, ожидающие решения пользователя. */
    fun syncConflicts(): List<VaultMerger.Conflict> = pendingConflicts

    /** Разрешает конфликт: true — взять удалённую версию, false — локальную. */
    fun resolveConflict(conflict: VaultMerger.Conflict, takeRemote: Boolean) {
        val result = pendingMergeResult ?: return
        val merged = result.secrets.toMutableMap()
        val chosen = if (takeRemote) conflict.remote else conflict.local
        merged[conflict.id] = chosen
        val categories = result.categories.toMutableMap()
        categories[conflict.id] = chosen
        pendingMergeResult = result.copy(secrets = merged, categories = categories)
        pendingConflicts = pendingConflicts.filterNot { it.id == conflict.id }
        data = VaultMerger.apply(data, pendingMergeResult!!)
        publish()
        persist(force = true)
    }

    /** Загружает предложенную копию — кнопка на карточке в сейфе. */
    fun restoreOfferedBackup() {
        viewModelScope.launch {
            val token = driveToken()
            if (token == null) {
                _backup.update {
                    it.copy(offerRestore = false, error = "Нет доступа к Google Drive: войдите в аккаунт заново")
                }
                return@launch
            }
            restoreBackup(token)
        }
    }

    /** Убирает карточку «есть копия полнее» до следующего запуска. */
    fun dismissRestoreOffer() = _backup.update { it.copy(offerRestore = false) }

    /** Общий путь восстановления: заменить локальные данные копией и записать их на диск. */
    private fun applyRestore(restored: VaultData, modifiedTime: String?, toast: String?) {
        data = restored
        guardChecked = true
        // Восстановление — осознанное действие пользователя, поэтому здесь файл пишется
        // даже если он прежде не читался: иначе восстановиться было бы невозможно.
        persist(force = true)
        publish()
        restored.categories.forEach { ensureIconFor(it.id) }
        // Файл на диске снова в порядке — снимаем блокировку записи.
        _state.update { it.copy(vaultDamaged = null) }
        if (toast != null) _state.update { it.copy(toast = toast) }
        _backup.update {
            it.copy(
                hasRemote = true,
                remoteModified = modifiedTime,
                remoteSecrets = restored.secrets.size,
                offerRestore = false,
                phraseRequired = false,
            )
        }
    }

    fun signInDemo() {
        data = data.copy(profile = UserProfile(name = "Локальный режим", email = "local@device", provider = "local", isDemo = true))
        persist()
        publish()
        _state.update { it.copy(phase = Phase.READY, authError = null, authLoading = false) }
    }

    fun clearAuthError() = _state.update { it.copy(authError = null) }

    fun setAuthError(message: String) = _state.update { it.copy(authError = message, authLoading = false) }

    fun signInGoogle(activity: Activity) {
        val clientId = _state.value.display.googleClientId.trim()
        if (clientId.isBlank()) {
            _state.update {
                it.copy(
                    authLoading = false,
                    authError = "Client ID не задан.\n\n" +
                        "Разверните «Настроить Google-вход» и вставьте Client ID веб-записи из Google Cloud. " +
                        "Без него Google не может подтвердить приложение, поэтому остаётся только локальный режим.",
                )
            }
            return
        }
        _state.update { it.copy(authLoading = true, authError = null) }
        viewModelScope.launch {
            runCatching { GoogleSignIn(activity).signIn(clientId) }
                .onSuccess { profile ->
                    data = data.copy(profile = profile)
                    persist()
                    publish()
                    // Аккаунт мог смениться — старый токен Drive больше не подходит.
                    DriveAuth.forget()
                    drivePrimed = false
                    primeDrive()
                    _state.update {
                        it.copy(
                            phase = Phase.READY,
                            authLoading = false,
                            authError = null,
                            toast = "Добро пожаловать, ${profile.name}!",
                        )
                    }
                }
                .onFailure { e ->
                    if (e is GetCredentialCancellationException) {
                        _state.update { it.copy(authLoading = false, toast = "Вход отменён") }
                    } else {
                        _state.update { it.copy(authLoading = false, authError = describeGoogleError(e)) }
                    }
                }
        }
    }

    /**
     * Выход из аккаунта.
     *
     * Локальный сейф при этом не трогаем: он остаётся на устройстве. Но копия
     * в Drive привязана к аккаунту, поэтому после входа в другой аккаунт данные
     * не смешаются — у каждого аккаунта своя копия.
     */
    fun signOut() {
        data = data.copy(profile = null)
        persist()
        publish()
        DriveAuth.forget()
        autoBackupJob?.cancel()
        syncJob?.cancel()
        driveKey = null
        guardChecked = false
        drivePrimed = false
        lastSeenRemoteId = null
        lastSeenRemoteTime = null
        _backup.value = BackupState()
        _state.update { it.copy(phase = Phase.AUTH) }
    }

    fun consumeToast() = _state.update { it.copy(toast = null) }

    fun showToast(message: String) = _state.update { it.copy(toast = message) }

    // ---------------- Настройки отображения ----------------

    fun setThemeSet(id: String) = scope { container.settings.setThemeSet(id) }
    fun setDarkMode(mode: DarkMode) = scope { container.settings.setDarkMode(mode) }
    fun setDynamicColor(value: Boolean) = scope { container.settings.setDynamicColor(value) }
    fun setGlassEffects(value: Boolean) = scope { container.settings.setGlassEffects(value) }
    fun setCardOpacity(value: Float) = scope { container.settings.setCardOpacity(value) }
    fun setBackgroundOpacity(value: Float) = scope { container.settings.setBackgroundOpacity(value) }
    fun setBorderOpacity(value: Float) = scope { container.settings.setBorderOpacity(value) }
    fun setSplashEnabled(value: Boolean) = scope { container.settings.setSplashEnabled(value) }
    fun setAiSuggest(value: Boolean) = scope { container.settings.setAiSuggest(value) }
    fun setGoogleClientId(value: String) = scope { container.settings.setGoogleClientId(value) }
    fun setBiometric(value: Boolean) = scope { container.settings.setBiometric(value) }
    fun setRememberSignIn(value: Boolean) = scope { container.settings.setRememberSignIn(value) }

    /**
     * Ключ копии только на этом устройстве.
     *
     * При включении копия шифруется ключом устройства: в Drive ключ не кладём,
     * поэтому перенос на другое устройство потребует фразы.
     */
    fun setKeyOnDeviceOnly(value: Boolean) = scope {
        container.settings.setKeyOnDeviceOnly(value)
        // Ключ в памяти больше не подходит — сбрасываем, чтобы он пересоздался.
        driveKey = null
        guardChecked = false
        drivePrimed = false
    }

    /** Автоматическая копия после изменений: включить или выключить. */
    fun setAutoBackup(value: Boolean) = scope {
        container.settings.setAutoBackup(value)
        if (value) {
            drivePrimed = false
            primeDrive()
        } else {
            autoBackupJob?.cancel()
            _backup.update { it.copy(autoActive = false, autoSavedAt = null) }
        }
    }

    private fun scope(block: suspend () -> Unit) {
        viewModelScope.launch { block() }
    }

    // ---------------- Секреты и категории ----------------

    fun categoryOf(id: String?): Category? = data.categories.firstOrNull { it.id == id }

    fun saveSecret(secret: Secret) {
        val now = System.currentTimeMillis()
        val exists = data.secrets.any { it.id == secret.id }
        val updated = if (exists) {
            data.secrets.map { if (it.id == secret.id) secret.copy(updatedAt = now) else it }
        } else {
            data.secrets + secret.copy(updatedAt = now)
        }
        // Удалённая ранее запись снова появилась — убираем её надгробье.
        val tombstones = data.deletedSecrets - secret.id
        data = data.copy(secrets = updated, deletedSecrets = tombstones)
        logChange(
            action = if (exists) ChangeEntry.Action.CHANGED else ChangeEntry.Action.ADDED,
            title = secret.title.ifBlank { "Без названия" },
            secretId = secret.id,
            categoryId = secret.categoryId,
        )
        publish()
        persist()
    }

    fun deleteSecret(id: String) {
        val secret = data.secrets.firstOrNull { it.id == id }
        // Запись не исчезает совсем — остаётся надгробье, чтобы копия с другого
        // устройства не воскресила её.
        data = data.copy(
            secrets = data.secrets.filterNot { it.id == id },
            deletedSecrets = data.deletedSecrets + (id to System.currentTimeMillis()),
        )
        logChange(
            action = ChangeEntry.Action.DELETED,
            title = secret?.title?.ifBlank { "Без названия" } ?: "Запись",
            secretId = id,
            categoryId = secret?.categoryId,
        )
        publish()
        persist()
    }

    fun toggleFavorite(id: String) {
        data = data.copy(secrets = data.secrets.map { if (it.id == id) it.copy(isFavorite = !it.isFavorite) else it })
        publish()
        persist()
    }

    fun saveCategory(category: Category) {
        val updated = if (data.categories.any { it.id == category.id }) {
            data.categories.map { if (it.id == category.id) category else it }
        } else {
            data.categories + category
        }
        data = data.copy(categories = updated)
        persist()
        publish()
        ensureIconFor(category.id)
    }

    /** Создаёт категорию и возвращает её. */
    private fun createCategory(
        name: String,
        type: CategoryType,
        description: String,
        brandDomain: String?,
    ): Category {
        val created = Category(
            name = name,
            type = type,
            description = description,
            colorSeed = Defaults.seedFor(name),
            brandDomain = brandDomain,
            iconUrl = brandDomain?.let { ru.opencode.safe.data.icons.IconRepository.logoUrl(it) },
        )
        saveCategory(created)
        return created
    }

    fun deleteCategory(id: String) {
        val category = data.categories.firstOrNull { it.id == id }
        data = data.copy(
            categories = data.categories.filterNot { it.id == id },
            secrets = data.secrets.filterNot { it.categoryId == id },
            // Категория удалена — оставляем надгробье, иначе копия с другого
            // устройства вернёт её вместе с записями.
            deletedCategories = data.deletedCategories + id,
            deletedSecrets = data.deletedSecrets +
                data.secrets.filter { it.categoryId == id }.map { it.id to System.currentTimeMillis() },
        )
        logChange(
            action = ChangeEntry.Action.DELETED,
            title = category?.name ?: "Категория",
            categoryId = id,
        )
        publish()
        persist()
    }

    /** Ищет логотип категории в интернете, при неудаче — рисует иконку с инициалами. */
    fun ensureIconFor(categoryId: String) {
        val category = categoryOf(categoryId) ?: return
        if (!category.iconFile.isNullOrBlank()) return
        viewModelScope.launch {
            val domain = category.brandDomain
                ?: BrandCatalog.detect(category.name)?.domain
            val resolved = if (domain != null) container.icons.resolveForBrand(domain)
            else container.icons.resolveForQuery(category.name)
            val generated = container.icons.ensureGenerated(
                category.name,
                category.colorSeed.takeIf { it != 0L } ?: Defaults.seedFor(category.name),
            )
            val file = resolved.file ?: generated
            updateCategorySilently(
                categoryId,
                category.copy(
                    iconFile = file.name,
                    iconUrl = resolved.remoteUrl,
                    brandDomain = resolved.brandDomain ?: category.brandDomain,
                ),
            )
        }
    }

    /** Ручной поиск логотипа по запросу пользователя (например «Яндекс»). */
    fun resolveIconFor(categoryId: String, query: String) {
        viewModelScope.launch {
            val category = categoryOf(categoryId) ?: return@launch
            val resolved = container.icons.resolveForQuery(query)
            val file = resolved.file ?: container.icons.ensureGenerated(
                category.name,
                category.colorSeed.takeIf { it != 0L } ?: Defaults.seedFor(category.name),
            )
            updateCategorySilently(
                categoryId,
                category.copy(
                    iconFile = file.name,
                    iconUrl = resolved.remoteUrl ?: category.iconUrl,
                    brandDomain = resolved.brandDomain ?: category.brandDomain,
                ),
            )
            _state.update {
                it.copy(
                    toast = if (resolved.file != null) "Логотип «${resolved.brandName ?: query}» найден в интернете"
                    else "Логотип не найден — сгенерирована иконка",
                )
            }
        }
    }

    fun createEmptySecret(categoryId: String): Secret {
        val category = categoryOf(categoryId)
        val type = category?.type ?: CategoryType.OTHER
        val secret = Secret(
            categoryId = categoryId,
            type = type,
            title = "",
            value = "",
            description = "",
            // Типовые поля типа (у карты — срок, CVV, PIN): их сразу можно заполнить и копировать.
            fields = FieldTemplates.seed(type),
        )
        saveSecret(secret)
        return secret
    }

    fun regenerateIcon(categoryId: String) {        viewModelScope.launch {
            val category = categoryOf(categoryId) ?: return@launch
            val resolved = category.brandDomain?.let { container.icons.resolveForBrand(it) }
            val generated = container.icons.ensureGenerated(category.name, System.currentTimeMillis())
            updateCategorySilently(
                categoryId,
                category.copy(
                    iconFile = resolved?.file?.name ?: generated.name,
                    iconUrl = resolved?.remoteUrl,
                ),
            )
        }
    }

    private fun updateCategorySilently(categoryId: String, category: Category) {
        data = data.copy(categories = data.categories.map { if (it.id == categoryId) category else it })
        persist()
        publish()
    }

    // ---------------- Бренды и поиск по изображениям ----------------

    fun brandIcon(domain: String?): String? {
        if (domain.isNullOrBlank()) return null
        data.brandIcons[domain]?.let { if (container.icons.fileFor(it) != null) return it }
        data.categories.firstOrNull { it.brandDomain == domain }?.iconFile?.let { return it }
        return null
    }

    /** Ищет логотип бренда в интернете (или рисует заглушку) и запоминает его. */
    fun ensureBrandIcon(domain: String, name: String) {
        if (domain.isBlank()) return
        if (data.brandIcons[domain]?.let { container.icons.fileFor(it) } != null) return
        if (!brandIconRequests.add(domain)) return
        viewModelScope.launch {
            val resolved = container.icons.resolveForBrand(domain)
            val file = resolved.file ?: container.icons.ensureGenerated(name, Defaults.seedFor(name))
            data = data.copy(brandIcons = data.brandIcons + (domain to file.name))
            persist()
            publish()
        }
    }

    fun secretsWithImages(): List<Secret> = data.secrets.filter { !it.imageUrl.isNullOrBlank() }

    fun secretsByIds(ids: List<String>): List<Secret> {
        val byId = data.secrets.associateBy { it.id }
        return ids.mapNotNull { byId[it] }
    }

    fun clearImageSearch() {
        _imageSearch.value = ImageSearchState()
    }

    /** Поиск по изображению: агент распознаёт бренд/тип, затем ищем совпадения в сейфе. */
    fun runImageSearch(bytes: ByteArray) {
        _imageSearch.update { it.copy(running = true, error = null, result = null, matches = emptyList()) }
        viewModelScope.launch {
            val outcome = runCatching {
                container.analyzer.analyze(
                    AgentInput(text = "", images = listOf(bytes), sourceLabel = "поиск по изображению"),
                    data.ai,
                    data.categories,
                )
            }
            outcome.onSuccess { result ->
                _imageSearch.update {
                    it.copy(running = false, result = result, matches = matchSecrets(result).map { s -> s.id })
                }
            }.onFailure { e ->
                _imageSearch.update { it.copy(running = false, error = e.message ?: "Не удалось распознать изображение") }
            }
        }
    }

    private fun matchSecrets(result: AgentResult): List<Secret> {
        val matchedCategoryId = result.matchedCategoryId
        return data.secrets
            .map { secret ->
                val category = categoryOf(secret.categoryId)
                var score = 0
                if (!result.brandDomain.isNullOrBlank() &&
                    (secret.brandDomain == result.brandDomain || category?.brandDomain == result.brandDomain)
                ) score += 4
                if (!result.brandName.isNullOrBlank() &&
                    (secret.tags.any { it.equals(result.brandName, true) } || category?.name.equals(result.brandName, true))
                ) score += 3
                if (matchedCategoryId != null && secret.categoryId == matchedCategoryId) score += 2
                if (secret.type == result.type) score += 1
                secret to score
            }
            .filter { it.second > 0 }
            .sortedByDescending { it.second }
            .map { it.first }
    }

    // ---------------- Анализ ----------------

    fun setAnalyzeInput(text: String) = _analyze.update { it.copy(input = text, error = null) }

    fun setImageUrl(url: String?) = _analyze.update { it.copy(imageUrl = url) }

    fun resetAnalyze() {
        _analyze.value = AnalyzeState()
    }

    fun attachBytes(bytes: ByteArray, name: String?) =
        _analyze.update { it.copy(images = it.images + bytes, attachmentName = name, error = null) }

    fun clearAttachments() = _analyze.update { it.copy(images = emptyList(), attachmentName = null, imageUrl = null) }

    fun readClipboard(context: Context) {
        val manager = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val clip = manager.primaryClip ?: run {
            _analyze.update { it.copy(error = "Буфер обмена пуст") }
            return
        }
        if (clip.itemCount == 0) {
            _analyze.update { it.copy(error = "Буфер обмена пуст") }
            return
        }
        val item = clip.getItemAt(0)
        val uri = item.uri
        if (uri != null) {
            attachFromUri(context, uri)
            return
        }
        val text = item.coerceToText(context)?.toString().orEmpty()
        if (text.isBlank()) {
            _analyze.update { it.copy(error = "В буфере нет текста") }
            return
        }
        applyClipboardText(text)
    }

    private fun applyClipboardText(text: String) {
        val trimmed = text.trim()
        if (Heuristics.isUrl(trimmed) && Heuristics.isImageUrl(trimmed)) {
            _analyze.update { it.copy(imageUrl = trimmed, input = it.input.ifBlank { trimmed }) }
        } else {
            _analyze.update { it.copy(input = trimmed, error = null) }
        }
    }

    fun attachFromUri(context: Context, uri: Uri) {
        viewModelScope.launch {
            val payload = withContext(Dispatchers.IO) { readUri(context, uri) }
            if (payload == null) {
                _analyze.update { it.copy(error = "Не удалось прочитать файл") }
                return@launch
            }
            val name = queryName(context, uri)
            if (payload.isImage) {
                attachBytes(payload.bytes, name)
            } else {
                _analyze.update {
                    it.copy(input = payload.text ?: it.input, attachmentName = name, error = null)
                }
            }
        }
    }

    /**
     * Копирует в буфер обмена.
     *
     * Буфер живёт дольше, чем нужно: в Android 13+ его содержимое показывается
     * в системном тосте, и следующее приложение может его прочитать. Поэтому
     * копирование помечается как «чувствительное», а через минуту буфер очищается.
     */
    fun copyToClipboard(context: Context, text: String, label: String = "Секрет") {
        val manager = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val clip = ClipData.newPlainText(label, text)
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
            clip.description.extras = android.os.PersistableBundle().apply {
                putBoolean(android.content.ClipDescription.EXTRA_IS_SENSITIVE, true)
            }
        }
        manager.setPrimaryClip(clip)
        _state.update { it.copy(toast = "Скопировано в буфер. Через минуту буфер будет очищен.") }
        viewModelScope.launch {
            delay(CLIPBOARD_CLEAR_DELAY_MS)
            // Очищаем, только если в буфере всё ещё наш секрет: пользователь мог
            // скопировать что-то другое, и тогда стирать его нельзя.
            val current = runCatching { manager.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString() }.getOrNull()
            if (current == text) {
                // clearPrimaryClip() появился в API 28; на 26–27 просто затираем текст.
                if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.P) {
                    manager.clearPrimaryClip()
                } else {
                    manager.setPrimaryClip(ClipData.newPlainText("", ""))
                }
            }
        }
    }

    fun runAnalyze() {
        val current = _analyze.value
        if (current.input.isBlank() && current.images.isEmpty() && current.imageUrl.isNullOrBlank()) {
            _analyze.update { it.copy(error = "Добавьте текст, файл или ссылку") }
            return
        }
        _analyze.update { it.copy(running = true, error = null, status = "Агент изучает находку…", result = null) }
        viewModelScope.launch {
            val images = current.images.toMutableList()
            if (images.isEmpty() && !current.imageUrl.isNullOrBlank()) {
                withContext(Dispatchers.IO) { fetchBytes(current.imageUrl) }?.let { bytes ->
                    images.add(bytes)
                    _analyze.update { it.copy(status = "Загружено изображение по ссылке…") }
                }
            }
            val input = AgentInput(
                text = current.input,
                images = images,
                imageUrl = current.imageUrl,
                sourceLabel = current.attachmentName ?: if (images.isNotEmpty()) "изображение" else "текст",
            )
            val result = runCatching {
                container.analyzer.analyze(input, data.ai, data.categories)
            }
            result.onSuccess { agentResult ->
                val stored = if (images.isNotEmpty() && current.images.isEmpty()) listOf(images.last()) else current.images
                _analyze.update {
                    it.copy(
                        running = false,
                        result = agentResult,
                        images = stored,
                        status = null,
                        error = null,
                    )
                }
            }.onFailure { e ->
                _analyze.update { it.copy(running = false, status = null, error = e.message ?: "Ошибка анализа") }
            }
        }
    }

    /**
     * Сохраняет найденный секрет: в существующую или только что созданную категорию.
     *
     * [draft] — то, что пользователь видел и правил на экране анализа. Раньше секрет
     * собирался из ответа агента, и правки (в том числе примечание) терялись.
     */
    fun saveAnalyzedResult(
        targetCategoryId: String?,
        newCategoryName: String? = null,
        draft: AnalysisDraft? = null,
    ): Secret? {
        val result = _analyze.value.result ?: return null
        // Если предложение новых категорий выключено, находка идёт в системную категорию
        // своего типа — переключатель в настройках теперь действительно влияет на дело.
        val allowNewCategory = _state.value.display.aiSuggestCategory
        val category = when {
            targetCategoryId != null -> categoryOf(targetCategoryId)
            !allowNewCategory -> categoryOf(
                data.categories.firstOrNull { it.type == result.type }?.id,
            ) ?: categoryOf(
                data.categories.firstOrNull {
                    it.name.equals(Defaults.systemCategoryName(result.type), ignoreCase = true)
                }?.id,
            ) ?: createCategory(
                Defaults.systemCategoryName(result.type),
                result.type,
                result.description,
                result.brandDomain,
            )

            else -> {
                val name = newCategoryName?.trim().takeUnless { it.isNullOrBlank() }
                    ?: result.categoryName.ifBlank { Defaults.systemCategoryName(result.type) }
                createCategory(
                    name,
                    result.type,
                    AnalysisDraftMerger.text(draft?.description.orEmpty(), result.description),
                    result.brandDomain,
                )
            }
        } ?: return null

        val title = AnalysisDraftMerger.text(draft?.title.orEmpty(), result.title)
        val description = AnalysisDraftMerger.text(draft?.description.orEmpty(), result.description)
        val note = AnalysisDraftMerger.text(draft?.note.orEmpty(), result.note)

        // Значения, проверенные на экране анализа; если их не передали — раскладываем из ответа агента.
        val draftFields = draft?.fields
        val fields = if (draftFields != null) {
            AnalysisDraftMerger.fields(draftFields, result.fields)
        } else {
            FieldTemplates.merge(result.type, result.fields)
        }

        val secret = Secret(
            categoryId = category.id,
            type = result.type,
            title = title.ifBlank { category.name },
            value = result.value,
            description = description,
            note = note,
            imageUrl = _analyze.value.imageUrl,
            brandDomain = result.brandDomain,
            detailedInfo = result.detailedInfo,
            links = result.links,
            tags = result.brandName?.let { listOf(it) } ?: emptyList(),
            foundByAgent = result.source == AgentSource.AI,
            fields = fields.filter { it.label.isNotBlank() || it.value.isNotBlank() },
        )
        saveSecret(secret)
        _state.update { it.copy(toast = "Добавлено в «${category.name}»") }
        return secret
    }

    // ---------------- ИИ-настройки ----------------

    fun saveAiConfig(config: AiConfig) {
        // Отмечаем время изменения: настройки ИИ должны переезжать на другое
        // устройство вместе с сейфом, и более свежие должны побеждать.
        data = data.copy(
            ai = AiProviders.normalized(config),
            aiUpdatedAt = System.currentTimeMillis(),
        )
        persist()
        publish()
    }

    fun testAiConfig(config: AiConfig, onResult: (String) -> Unit) {
        viewModelScope.launch {
            val message = runCatching {
                val models = container.aiClient.models(config)
                "Соединение установлено. Доступно моделей: ${models.size}."
            }.getOrElse { "Ошибка: ${it.message}" }
            _state.update { it.copy(toast = message) }
            onResult(message)
        }
    }

    fun loadModels(config: AiConfig, onResult: (Result<List<String>>) -> Unit) {
        viewModelScope.launch {
            val result = runCatching { container.aiClient.models(config) }
            onResult(result)
        }
    }

    // ---------------- Резервная копия (Google Drive) ----------------

    fun clearBackupStatus() = _backup.update { it.copy(message = null, error = null) }

    /** Проверяет, есть ли в Google Drive сохранённая копия. */
    fun refreshDriveBackup(token: String) {
        _backup.update { it.copy(running = true, error = null, message = null) }
        syncStarted(SyncDirection.DOWN)
        viewModelScope.launch {
            runCatching { withContext(Dispatchers.IO) { drive.findBackupAny(token, accountKey()) } }
                .onSuccess { file ->
                    // Заодно смотрим, есть ли предыдущая версия — её можно откатить.
                    val previous = runCatching {
                        withContext(Dispatchers.IO) { drive.findPreviousAny(token, accountKey()) }
                    }.getOrNull()
                    _backup.update {
                        it.copy(
                            running = false,
                            hasRemote = file != null,
                            remoteModified = file?.modifiedTime,
                            hasPrevious = previous != null,
                            phraseRequired = false,
                        )
                    }
                    syncFinished(ok = true)
                }
                .onFailure { e ->
                    _backup.update { it.copy(running = false, error = e.message ?: "Не удалось проверить копии") }
                    syncFinished(ok = false)
                }
        }
    }

    // ---------------- Автоматическая копия: ключ лежит рядом с копией в Drive ----------------

    /**
     * Тихо получает доступ к Google Drive, если разрешение уже выдано. Окна согласия здесь
     * не показываем — их вызывают только кнопки на экране резервной копии.
     */
    private suspend fun driveToken(): String? {
        DriveAuth.cachedToken()?.let { return it }
        val profile = data.profile ?: return null
        if (profile.isDemo) return null
        return DriveAuth.silentToken(getApplication(), profile.email)
    }

    /**
     * Ключ шифрования копии.
     *
     * Обычно ключ лежит рядом с копией в Drive — отдельным файлом в скрытой папке,
     * поэтому перенос на другое устройство не требует фразы. Если пользователь
     * включил «ключ только на этом устройстве», ключ в Drive не кладём: копия
     * шифруется ключом устройства, и прочитать её на другом устройстве нельзя.
     */
    private suspend fun driveKey(token: String, create: Boolean = true): ByteArray? {
        driveKey?.let { return it }
        val deviceOnly = _state.value.display.keyOnDeviceOnly
        if (deviceOnly) {
            val created = deviceKey ?: BackupCrypto.newKey().also { deviceKey = it }
            return created
        }
        val candidates = driveKeys(token)
        if (candidates.isNotEmpty()) {
            driveKey = candidates.first()
            return candidates.first()
        }
        // Ключа нет. При чтении новый ключ не создаём: иначе он лёг бы рядом со
        // старой копией, и копия стала бы нечитаемой уже навсегда.
        if (!create) return null
        val created = BackupCrypto.newKey()
        val existing = runCatching { drive.findKeyAny(token, accountKey()) }.getOrNull()
        drive.upload(token, drive.keyName(accountKey()), created, existing?.id)
        driveKey = created
        return created
    }

    /** Все подходящие ключи, от свежего к старому. */
    private suspend fun driveKeys(token: String): List<ByteArray> {
        val files = runCatching { drive.findAllKeys(token, accountKey()) }.getOrDefault(emptyList())
        return files.mapNotNull { file ->
            runCatching { drive.download(token, file.id) }.getOrNull()
        }.filter { it.size == BackupCrypto.KEY_LEN }
    }

    /**
     * Расшифровывает копию, перебирая все известные ключи.
     *
     * Ключ мог смениться (например, после обновления на другом устройстве),
     * и копия зашифрована прежним — его тоже нужно попробовать.
     */
    private suspend fun decryptVault(blob: ByteArray, token: String): VaultData? {
        val keys = driveKeys(token).ifEmpty {
            listOfNotNull(driveKey(token, create = false))
        }
        for (key in keys) {
            val json = runCatching {
                String(BackupCrypto.decryptWithKey(blob, key), Charsets.UTF_8)
            }.getOrNull() ?: continue
            val data = runCatching { VaultData.fromJson(JSONObject(json)) }.getOrNull() ?: continue
            // Запоминаем ключ, которым получилось, чтобы не перебирать в следующий раз.
            driveKey = key
            return data
        }
        return null
    }

    /** Ключ устройства для режима «ключ только на этом устройстве». */
    private var deviceKey: ByteArray? = null

    /**
     * Привязка копий к аккаунту.
     *
     * Без неё два разных Google-аккаунта писали бы в один и тот же файл, и сейфы
     * смешивались. Пустая строка — локальный режим.
     */
    private fun accountKey(): String? = data.profile
        ?.takeIf { !it.isDemo }
        ?.email
        ?.takeIf { it.isNotBlank() }

    /** Копия после каждого изменения. Небольшая задержка — чтобы не отправлять файл на каждое нажатие. */
    private fun scheduleAutoBackup() {
        needsRemoteBackup = true
        if (!_state.value.display.autoBackup) return
        val profile = data.profile ?: return
        if (profile.isDemo) return
        if (data.secrets.isEmpty()) return
        autoBackupJob?.cancel()
        autoBackupJob = viewModelScope.launch {
            delay(AUTO_BACKUP_DELAY_MS)
            autoBackupNow()
        }
    }

    private suspend fun autoBackupNow() {
        // Пустой сейф автоматически не выгружаем, чтобы не стереть хорошую копию в Drive.
        if (data.secrets.isEmpty()) return
        val token = driveToken() ?: run {
            _backup.update { it.copy(autoActive = false) }
            return
        }
        _backup.update { it.copy(autoActive = true) }
        val snapshot = data
        val payload = snapshot.toJson().toString().toByteArray(Charsets.UTF_8)
        val localSecrets = snapshot.secrets.size
        syncStarted(SyncDirection.UP)
        runCatching {
            withContext(Dispatchers.IO) {
                if (!guardChecked) checkRemoteSafe(token, localSecrets)
                val key = driveKey(token)
                    ?: throw IllegalStateException("Не удалось получить ключ копии")
                val blob = BackupCrypto.encryptWithKey(payload, key)
                val account = accountKey()
                val existing = drive.findBackupAny(token, account)
                val previous = drive.findPreviousAny(token, account)
                // Прежняя копия сохраняется отдельно — есть откат.
                drive.uploadBackupWithHistory(token, blob, existing?.id, previous?.id)
            }
        }
            .onSuccess { saved ->
                // Отмечаем выгруженным только если за время загрузки не появились новые правки.
                if (data === snapshot) needsRemoteBackup = false
                syncFinished(ok = true)
                _backup.update {
                    it.copy(
                        hasRemote = true,
                        remoteModified = saved.modifiedTime,
                        autoSavedAt = saved.modifiedTime,
                        error = null,
                    )
                }
            }
            .onFailure { e ->
                syncFinished(ok = false)
                _backup.update { it.copy(autoActive = false, error = e.message ?: "Не удалось сохранить копию") }
            }
    }

    /**
     * Перед первой в этой сессии автоматической копией смотрим, что лежит в Drive. Если там
     * копия с большим числом секретов (приложение открыли на новом устройстве) или копия
     * старого формата, автоматически перезаписывать её нельзя — иначе хорошая копия пропадёт.
     */
    private suspend fun checkRemoteSafe(token: String, localSecrets: Int) {
        val remote = drive.findBackupAny(token, accountKey())
        if (remote == null) {
            guardChecked = true
            return
        }
        val blob = drive.download(token, remote.id)
        if (BackupCrypto.isPassphraseBackup(blob)) {
            throw IllegalStateException(
                "В Google Drive лежит копия старого формата (с фразой). Чтобы её не затереть, автоматически " +
                    "не сохраняю. Нажмите «Сохранить сейчас», если готовы её заменить.",
            )
        }
        val state: BackupSafety.RemoteState = try {
            val known = decryptVault(blob, token)
            if (known != null) {
                BackupSafety.RemoteState.Known(known.secrets.size)
            } else {
                throw IllegalStateException("не удалось расшифровать копию ни одним ключом")
            }
        } catch (e: Exception) {
            // Прочитать не удалось — состояние копии неизвестно. Считать её пустой нельзя:
            // так хорошая копия затиралась бы молча. Останавливаем автокопию.
            BackupSafety.RemoteState.Unreadable(e.message ?: "не удалось расшифровать копию")
        }

        if (!BackupSafety.safeToOverwrite(localSecrets, state)) {
            val known = state as? BackupSafety.RemoteState.Known
            throw IllegalStateException(
                if (known != null) {
                    "В Google Drive копия, где секретов больше (${known.secrets} против $localSecrets). " +
                        "Автоматически не сохраняю, чтобы её не затереть: сначала «Восстановить из Google Drive»."
                } else {
                    "В Google Drive лежит копия, которую не удалось прочитать. Автоматически её не " +
                        "перезаписываю, чтобы не потерять данные: сначала «Восстановить из Google Drive»."
                },
            )
        }
        guardChecked = true
    }

    /** Ручное сохранение — явное действие, поэтому ничего не переспрашиваем. */
    fun createBackup(token: String) {
        _backup.update { it.copy(running = true, error = null, message = null) }
        syncStarted(SyncDirection.UP)
        val snapshot = data
        val payload = snapshot.toJson().toString().toByteArray(Charsets.UTF_8)
        viewModelScope.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                    val key = driveKey(token)
                        ?: throw IllegalStateException("Не удалось получить ключ копии")
                    val blob = BackupCrypto.encryptWithKey(payload, key)
                    val existing = drive.findBackupAny(token, accountKey())
                    drive.uploadBackup(token, blob, existing?.id)
                }
            }
                .onSuccess { saved ->
                    guardChecked = true
                    _backup.update {
                        it.copy(
                            running = false,
                            hasRemote = true,
                            remoteModified = saved.modifiedTime,
                            autoSavedAt = saved.modifiedTime,
                            error = null,
                            message = "Копия сохранена в Google Drive${formatRemoteTime(saved.modifiedTime)?.let { " · $it" } ?: ""}",
                        )
                    }
                    syncFinished(ok = true)
                }
                .onFailure { e ->
                    _backup.update { it.copy(running = false, error = e.message ?: "Не удалось сохранить копию") }
                    syncFinished(ok = false)
                }
        }
    }

    /**
     * Скачивает копию и заменяет локальные данные. Обычно копия зашифрована ключом, который
     * лежит рядом в Drive, — тогда фраза не нужна. Копии, сделанные старыми версиями, шифровались
     * фразой: для них просим её ввести.
     */
    fun restoreBackup(token: String, passphrase: String? = null) {
        _backup.update { it.copy(running = true, error = null, message = null) }
        syncStarted(SyncDirection.DOWN)
        viewModelScope.launch {
            val result = runCatching {
                withContext(Dispatchers.IO) {
                    val file = drive.findBackupAny(token, accountKey())
                        ?: throw IllegalStateException("В Google Drive нет резервной копии")
                    val blob = drive.download(token, file.id)
                    val restored = if (BackupCrypto.isPassphraseBackup(blob)) {
                        // Старая копия: она шифровалась фразой, ключа рядом нет.
                        val phrase = passphrase?.takeIf { it.isNotBlank() } ?: throw PhraseRequired()
                        val json = String(BackupCrypto.decrypt(blob, phrase.toCharArray()), Charsets.UTF_8)
                        VaultData.fromJson(JSONObject(json))
                    } else {
                        decryptVault(blob, token)
                            ?: throw IllegalStateException("Ключ копии не найден — расшифровать её нельзя")
                    }
                    restored to file
                }
            }
            result
                .onSuccess { (restored, file) ->
                    applyRestore(restored, file.modifiedTime, toast = null)
                    _backup.update {
                        it.copy(
                            running = false,
                            message = "Данные восстановлены: ${restored.secrets.size} секретов · ${restored.categories.size} категорий",
                        )
                    }
                    syncFinished(ok = true)
                }
                .onFailure { e ->
                    val message = when {
                        e is PhraseRequired -> "Копия сделана старой версией — введите фразу, которой она шифровалась"
                        e is AEADBadTagException -> "Расшифровать копию не удалось: неверная фраза или ключ не подходит"
                        else -> e.message
                    }
                    _backup.update {
                        it.copy(
                            running = false,
                            phraseRequired = e is PhraseRequired,
                            error = message ?: "Не удалось восстановить копию",
                        )
                    }
                    syncFinished(ok = false)
                }
        }
    }

    /** Копия сделана с фразой — без неё не расшифровать. */
    private class PhraseRequired : Exception()

    /**
     * Откат к предыдущей версии копии.
     *
     * При каждом автоматическом сохранении прежняя копия сохраняется отдельно —
     * на случай, если последнее изменение оказалось лишним.
     */
    fun restorePreviousBackup(token: String) {
        _backup.update { it.copy(running = true, error = null, message = null) }
        syncStarted(SyncDirection.DOWN)
        viewModelScope.launch {
            val result = runCatching {
                withContext(Dispatchers.IO) {
                    val file = drive.findPreviousAny(token, accountKey())
                        ?: throw IllegalStateException("Предыдущей версии копии нет")
                    val blob = drive.download(token, file.id)
                    if (BackupCrypto.isPassphraseBackup(blob)) throw PhraseRequired()
                    val restored = decryptVault(blob, token)
                        ?: throw IllegalStateException("Ключ копии не найден — расшифровать её нельзя")
                    restored to file
                }
            }
            result
                .onSuccess { (restored, file) ->
                    applyRestore(restored, file.modifiedTime, toast = "Возвращена предыдущая версия копии")
                    _backup.update {
                        it.copy(
                            running = false,
                            message = "Возвращена предыдущая версия: ${restored.secrets.size} секретов",
                        )
                    }
                    syncFinished(ok = true)
                }
                .onFailure { e ->
                    _backup.update {
                        it.copy(
                            running = false,
                            error = e.message ?: "Не удалось вернуть предыдущую версию",
                        )
                    }
                    syncFinished(ok = false)
                }
        }
    }

    private fun formatRemoteTime(raw: String?): String? = runCatching {
        raw ?: return null
        val parser = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US)
        parser.timeZone = java.util.TimeZone.getTimeZone("UTC")
        parser.parse(raw.take(19))?.let { SimpleDateFormat("dd.MM.yyyy HH:mm", Locale.getDefault()).format(it) }
    }.getOrNull()

    // ---------------- Вспомогательное ----------------

    private suspend fun fetchBytes(url: String): ByteArray? = withContext(Dispatchers.IO) {
        runCatching {
            val request = Request.Builder().url(url).header("User-Agent", "SafeApp/1.0").get().build()
            container.http.newCall(request).execute().use { it.body?.bytes() }
        }.getOrNull()
    }

    private data class UriPayload(val bytes: ByteArray, val isImage: Boolean, val text: String?)

    private fun readUri(context: Context, uri: Uri): UriPayload? = runCatching {
        val resolver = context.contentResolver
        val type = resolver.getType(uri).orEmpty()
        val bytes = resolver.openInputStream(uri)?.use { it.readBytes() } ?: return null
        if (type.startsWith("image/") || looksLikeImage(bytes)) {
            UriPayload(bytes, true, null)
        } else {
            val text = runCatching { String(bytes, Charsets.UTF_8) }.getOrNull()
            UriPayload(bytes, false, text)
        }
    }.getOrNull()

    private fun looksLikeImage(bytes: ByteArray): Boolean =
        bytes.size >= 4 && (bytes[0] == 0x89.toByte() || (bytes[0] == 0xFF.toByte() && bytes[1] == 0xD8.toByte()))

    private fun queryName(context: Context, uri: Uri): String? = runCatching {
        context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            val idx = cursor.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
            if (idx >= 0 && cursor.moveToFirst()) cursor.getString(idx) else null
        }
    }.getOrNull() ?: uri.lastPathSegment
}
