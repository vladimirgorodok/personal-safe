package ru.opencode.safe.data.sync

import org.json.JSONArray
import org.json.JSONObject
import ru.opencode.safe.data.model.Category
import ru.opencode.safe.data.model.Secret
import ru.opencode.safe.data.model.SecretField
import ru.opencode.safe.data.model.SecretLink
import ru.opencode.safe.data.model.VaultData
import ru.opencode.safe.data.model.mapObj
import ru.opencode.safe.data.model.stringList
import java.util.UUID

/**
 * Состояние записи для слияния.
 *
 * У каждой записи есть время изменения, а у удалённой — «надгробье»: она помечена
 * как удалённая, но не исчезает. Это нужно, чтобы удаление на одном устройстве
 * не воскресилось копией с другого.
 */
data class SyncRecord(
    val id: String,
    val updatedAt: Long,
    val deleted: Boolean,
    /** Что изменилось: полный снимок записи (для секретов и категорий). */
    val payload: JSONObject?,
)

/**
 * Снимок сейфа для обмена между устройствами.
 *
 * Формат v2 отличается от прежнего (v1 — просто список секретов) заголовком:
 * в нём есть идентификатор устройства, номер ревизии и время изменения. По этим
 * полям устройства понимают, какие записи менять, а какие оставлять.
 */
data class SyncSnapshot(
    val deviceId: String,
    val revision: Long,
    val updatedAt: Long,
    val secrets: Map<String, SyncRecord>,
    val categories: Map<String, SyncRecord>,
    /** Удалённые категории. */
    val deletedCategories: Set<String> = emptySet(),
    /** Настройки ИИ и время их изменения — тоже переезжают между устройствами. */
    val ai: JSONObject? = null,
    val aiUpdatedAt: Long = 0L,
) {
    val secretCount: Int get() = secrets.values.count { !it.deleted }
}

/**
 * Слияние сейфов двух устройств.
 *
 * Правило простое: по каждой записи побеждает та, у которой время изменения больше.
 * Если время совпало (правки делали одновременно) — запись помечается как конфликтная,
 * и решение принимает пользователь, а не молчаливый выбор.
 */
object VaultMerger {

    /** Результат слияния: записи и список конфликтов, которые нужно показать. */
    data class MergeResult(
        val secrets: Map<String, SyncRecord>,
        val categories: Map<String, SyncRecord>,
        val deletedCategories: Set<String>,
        /** Победившие настройки ИИ (более свежие) и их время. */
        val ai: JSONObject? = null,
        val aiUpdatedAt: Long = 0L,
        /** Конфликты: id записи и два варианта. */
        val conflicts: List<Conflict>,
    )

    /** Конфликт одной записи: две версии с одинаковым временем изменения. */
    data class Conflict(
        val id: String,
        val local: SyncRecord,
        val remote: SyncRecord,
    )

    /**
     * Сливает локальный и удалённый снимки.
     *
     * @param preferRemoteOnConflict что выбирать при равном времени: true — удалённый,
     *   false — локальный. По умолчанию конфликт отдаётся пользователю.
     */
    fun merge(
        local: SyncSnapshot,
        remote: SyncSnapshot,
        preferRemoteOnConflict: Boolean? = null,
    ): MergeResult {
        val secrets = mergeRecords(local.secrets, remote.secrets, preferRemoteOnConflict)
        val categories = mergeRecords(local.categories, remote.categories, preferRemoteOnConflict)
        val deleted = (local.deletedCategories + remote.deletedCategories)

        val conflicts = ArrayList<Conflict>()
        collectConflicts(local.secrets, remote.secrets, preferRemoteOnConflict, conflicts)
        collectConflicts(local.categories, remote.categories, preferRemoteOnConflict, conflicts)

        // Настройки ИИ: побеждает более свежая версия. Пустые настройки никогда
        // не затирают настроенные — иначе настройка «с чистого листа» на одном
        // устройстве стёрла бы рабочий ключ на другом.
        val ai = when {
            remote.ai == null -> local.ai
            local.ai == null -> remote.ai
            !isAiConfigured(remote.ai) && isAiConfigured(local.ai) -> local.ai
            remote.aiUpdatedAt > local.aiUpdatedAt -> remote.ai
            else -> local.ai
        }
        val aiUpdatedAt = maxOf(local.aiUpdatedAt, remote.aiUpdatedAt)

        return MergeResult(secrets, categories, deleted, ai, aiUpdatedAt, conflicts)
    }

    private fun mergeRecords(
        local: Map<String, SyncRecord>,
        remote: Map<String, SyncRecord>,
        preferRemote: Boolean?,
    ): Map<String, SyncRecord> {
        val out = LinkedHashMap<String, SyncRecord>()
        // Сначала локальные, потом удалённые: порядок не важен, важно содержимое.
        out.putAll(local)
        for ((id, record) in remote) {
            val mine = out[id]
            out[id] = when {
                mine == null -> record
                record.updatedAt > mine.updatedAt -> record
                record.updatedAt < mine.updatedAt -> mine
                // Время совпало: берём ту версию, что предпочитаем, но помечаем конфликт.
                else -> if (preferRemote == true) record else mine
            }
        }
        return out
    }

    private fun collectConflicts(
        local: Map<String, SyncRecord>,
        remote: Map<String, SyncRecord>,
        preferRemote: Boolean?,
        into: MutableList<Conflict>,
    ) {
        if (preferRemote != null) return
        for ((id, mine) in local) {
            val theirs = remote[id] ?: continue
            if (theirs.updatedAt != mine.updatedAt) continue
            // Конфликт только если версии действительно разные.
            if (theirs.deleted != mine.deleted) {
                into.add(Conflict(id, mine, theirs))
                continue
            }
            val a = mine.payload?.toString() ?: ""
            val b = theirs.payload?.toString() ?: ""
            if (a != b) into.add(Conflict(id, mine, theirs))
        }
    }

    // ---------- снимки ----------

    /** Собирает снимок сейфа для отправки на другое устройство. */
    fun snapshotOf(data: VaultData, deviceId: String, revision: Long, deletedCategories: Set<String>): SyncSnapshot {
        val secrets = LinkedHashMap<String, SyncRecord>()
        data.secrets.forEach { secret ->
            secrets[secret.id] = SyncRecord(
                id = secret.id,
                updatedAt = secret.updatedAt,
                deleted = false,
                payload = secretToJson(secret),
            )
        }
        val categories = LinkedHashMap<String, SyncRecord>()
        data.categories.forEach { category ->
            categories[category.id] = SyncRecord(
                id = category.id,
                updatedAt = category.createdAt,
                deleted = false,
                payload = categoryToJson(category),
            )
        }
        return SyncSnapshot(
            deviceId = deviceId,
            revision = revision,
            updatedAt = System.currentTimeMillis(),
            secrets = secrets,
            categories = categories,
            deletedCategories = deletedCategories,
            ai = ru.opencode.safe.data.model.aiToJson(data.ai),
            aiUpdatedAt = data.aiUpdatedAt,
        )
    }

    /** Читает снимок из JSON (формат v2). */
    fun fromJson(json: JSONObject): SyncSnapshot {
        val secrets = LinkedHashMap<String, SyncRecord>()
        json.optJSONObject("secrets")?.let { obj ->
            obj.keys().forEach { key ->
                val record = obj.optJSONObject(key) ?: return@forEach
                secrets[key] = readRecord(key, record)
            }
        }
        val categories = LinkedHashMap<String, SyncRecord>()
        json.optJSONObject("categories")?.let { obj ->
            obj.keys().forEach { key ->
                val record = obj.optJSONObject(key) ?: return@forEach
                categories[key] = readRecord(key, record)
            }
        }
        val deleted = json.optJSONArray("deletedCategories")?.let { arr ->
            (0 until arr.length()).mapNotNull { arr.optString(it).ifBlank { null } }.toSet()
        } ?: emptySet()
        return SyncSnapshot(
            deviceId = json.optString("deviceId"),
            revision = json.optLong("revision"),
            updatedAt = json.optLong("updatedAt"),
            secrets = secrets,
            categories = categories,
            deletedCategories = deleted,
            ai = json.optJSONObject("ai"),
            aiUpdatedAt = json.optLong("aiUpdatedAt"),
        )
    }

    private fun readRecord(id: String, obj: JSONObject): SyncRecord = SyncRecord(
        id = id,
        updatedAt = obj.optLong("updatedAt"),
        deleted = obj.optBoolean("deleted"),
        payload = obj.optJSONObject("value"),
    )

    /** Пишет снимок в JSON. */
    fun toJson(snapshot: SyncSnapshot): JSONObject = JSONObject().apply {
        put("version", 2)
        put("deviceId", snapshot.deviceId)
        put("revision", snapshot.revision)
        put("updatedAt", snapshot.updatedAt)
        put("secrets", JSONObject().apply {
            snapshot.secrets.forEach { (id, record) ->
                put(id, recordToJson(record))
            }
        })
        put("categories", JSONObject().apply {
            snapshot.categories.forEach { (id, record) ->
                put(id, recordToJson(record))
            }
        })
        put("deletedCategories", JSONArray().apply {
            snapshot.deletedCategories.forEach { put(it) }
        })
        snapshot.ai?.let { put("ai", it) }
        put("aiUpdatedAt", snapshot.aiUpdatedAt)
    }

    private fun recordToJson(record: SyncRecord): JSONObject = JSONObject().apply {
        put("updatedAt", record.updatedAt)
        put("deleted", record.deleted)
        record.payload?.let { put("value", it) }
    }

    private fun secretToJson(secret: Secret): JSONObject = JSONObject().apply {
        put("id", secret.id)
        put("categoryId", secret.categoryId)
        put("type", secret.type.name)
        put("title", secret.title)
        put("value", secret.value)
        put("description", secret.description)
        put("note", secret.note)
        put("fields", JSONArray().apply {
            secret.fields.forEach { put(JSONObject().put("label", it.label).put("value", it.value)) }
        })
        secret.imageUrl?.let { put("imageUrl", it) }
        secret.brandDomain?.let { put("brandDomain", it) }
        put("detailedInfo", secret.detailedInfo)
        put("links", JSONArray().apply {
            secret.links.forEach { put(JSONObject().put("title", it.title).put("url", it.url)) }
        })
        put("tags", JSONArray().apply { secret.tags.forEach { put(it) } })
        put("isFavorite", secret.isFavorite)
        put("foundByAgent", secret.foundByAgent)
        put("createdAt", secret.createdAt)
        put("updatedAt", secret.updatedAt)
    }

    private fun categoryToJson(category: Category): JSONObject = JSONObject().apply {
        put("id", category.id)
        put("name", category.name)
        put("type", category.type.name)
        put("description", category.description)
        put("colorSeed", category.colorSeed)
        category.iconUrl?.let { put("iconUrl", it) }
        category.iconFile?.let { put("iconFile", it) }
        category.brandDomain?.let { put("brandDomain", it) }
        put("isSystem", category.isSystem)
        put("createdAt", category.createdAt)
    }

    /**
     * Применяет слитый снимок к локальному сейфу.
     *
     * Записи, которых нет в снимке (удалены на другом устройстве), удаляются;
     * удалённые записи не воскрешаются.
     */
    fun apply(data: VaultData, merged: MergeResult): VaultData {
        val categories = data.categories
            .filter { merged.deletedCategories.contains(it.id).not() }
            .map { category ->
                val record = merged.categories[category.id] ?: return@map category
                categoryFromJson(record.payload) ?: category
            }
            .toMutableList()

        merged.categories.values.forEach { record ->
            if (record.deleted) return@forEach
            if (categories.any { it.id == record.id }) return@forEach
            categoryFromJson(record.payload)?.let { categories.add(it) }
        }

        val secrets = data.secrets.filterNot { secret ->
            // Запись удалена на другом устройстве — убираем и у нас.
            val record = merged.secrets[secret.id]
            record?.deleted == true || (record == null && merged.secrets.isNotEmpty())
        }.map { secret ->
            val record = merged.secrets[secret.id] ?: return@map secret
            secretFromJson(record.payload) ?: secret
        }.toMutableList()

        merged.secrets.values.forEach { record ->
            if (record.deleted) return@forEach
            if (secrets.any { it.id == record.id }) return@forEach
            secretFromJson(record.payload)?.let { secrets.add(it) }
        }

        // Надгробья удалений: собираем из снимка и из локальных.
        // Без них копия с другого устройства вернула бы запись обратно.
        val tombstones = data.deletedSecrets.toMutableMap()
        merged.secrets.forEach { (id, record) ->
            if (record.deleted) tombstones[id] = record.updatedAt
        }
        val keptIds = secrets.map { it.id }.toSet()
        data.secrets.filterNot { it.id in keptIds }.forEach {
            tombstones.putIfAbsent(it.id, it.updatedAt)
        }

        // Настройки ИИ: если в снимке более свежие — переносим их, чтобы на новом
        // устройстве агент сразу работал с тем же провайдером и ключом.
        val remoteAi = merged.ai
        val ai = when {
            remoteAi == null -> data.ai
            // Пустые настройки не затирают рабочий ключ.
            !isAiConfigured(remoteAi) && data.ai.isConfigured -> data.ai
            merged.aiUpdatedAt >= data.aiUpdatedAt -> ru.opencode.safe.data.model.aiFromJson(remoteAi)
            else -> data.ai
        }

        return data.copy(
            categories = categories,
            secrets = secrets,
            deletedSecrets = tombstones,
            deletedCategories = merged.deletedCategories + data.deletedCategories,
            ai = ai,
            aiUpdatedAt = maxOf(data.aiUpdatedAt, merged.aiUpdatedAt),
        )
    }

    private fun secretFromJson(obj: JSONObject?): Secret? {
        if (obj == null) return null
        val id = obj.optString("id").ifBlank { return null }
        return Secret(
            id = id,
            categoryId = obj.optString("categoryId"),
            type = ru.opencode.safe.data.model.CategoryType.fromName(obj.optString("type")),
            title = obj.optString("title"),
            value = obj.optString("value"),
            description = obj.optString("description"),
            note = obj.optString("note"),
            fields = obj.optJSONArray("fields").mapObj {
                SecretField(it.optString("label"), it.optString("value"))
            },
            imageUrl = obj.optString("imageUrl").ifBlank { null },
            brandDomain = obj.optString("brandDomain").ifBlank { null },
            detailedInfo = obj.optString("detailedInfo"),
            links = obj.optJSONArray("links").mapObj {
                SecretLink(it.optString("title"), it.optString("url"))
            },
            tags = obj.optJSONArray("tags").stringList(),
            isFavorite = obj.optBoolean("isFavorite"),
            foundByAgent = obj.optBoolean("foundByAgent"),
            createdAt = obj.optLong("createdAt", System.currentTimeMillis()),
            updatedAt = obj.optLong("updatedAt", System.currentTimeMillis()),
        )
    }

    private fun categoryFromJson(obj: JSONObject?): Category? {
        if (obj == null) return null
        val id = obj.optString("id").ifBlank { return null }
        return Category(
            id = id,
            name = obj.optString("name"),
            type = ru.opencode.safe.data.model.CategoryType.fromName(obj.optString("type")),
            description = obj.optString("description"),
            colorSeed = obj.optLong("colorSeed"),
            iconUrl = obj.optString("iconUrl").ifBlank { null },
            iconFile = obj.optString("iconFile").ifBlank { null },
            brandDomain = obj.optString("brandDomain").ifBlank { null },
            isSystem = obj.optBoolean("isSystem"),
            createdAt = obj.optLong("createdAt", System.currentTimeMillis()),
        )
    }

    /** Настроен ли агент: есть адрес, ключ и модель. */
    fun isAiConfigured(ai: JSONObject?): Boolean {
        if (ai == null) return false
        return ai.optString("baseUrl").isNotBlank() &&
            ai.optString("apiKey").isNotBlank() &&
            ai.optString("model").isNotBlank()
    }

    /** Новый идентификатор устройства. */
    fun newDeviceId(): String = "dev-" + UUID.randomUUID().toString().take(8)
}
