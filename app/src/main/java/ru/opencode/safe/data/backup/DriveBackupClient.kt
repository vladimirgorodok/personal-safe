package ru.opencode.safe.data.backup

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException

data class DriveFile(val id: String, val name: String, val modifiedTime: String?)

/**
 * Резервная копия в Google Drive через REST API. Файл лежит в скрытой папке приложения
 * (appDataFolder) — он не виден в «Моём диске» и доступен только этому приложению.
 */
class DriveBackupClient(private val http: OkHttpClient = OkHttpClient()) {

    fun findBackup(token: String): DriveFile? = find(token, backupName())

    /** Ключ шифрования автоматической копии — лежит рядом с копией, отдельным файлом. */
    fun findKey(token: String): DriveFile? = find(token, KEY_NAME)

    /**
     * Копия, предыдущая версия — для отката.
     *
     * Нужна, чтобы можно было вернуться назад, если новое состояние сейфа
     * оказалось неудачным.
     */
    fun findPrevious(token: String): DriveFile? = find(token, previousName())

    /**
     * Имя файла копии.
     *
     * В имя входит адрес аккаунта: два разных Google-аккаунта должны хранить
     * разные сейфы, а не смешивать их в одном файле.
     */
    fun backupName(account: String? = null): String =
        if (account.isNullOrBlank()) FILE_NAME else "${FILE_NAME_BASE}_${sanitizeAccount(account)}"

    fun previousName(account: String? = null): String =
        if (account.isNullOrBlank()) PREVIOUS_NAME else "${PREVIOUS_NAME_BASE}_${sanitizeAccount(account)}"

    /** Имя файла ключа — тоже привязано к аккаунту. */
    fun keyName(account: String? = null): String =
        if (account.isNullOrBlank()) KEY_NAME else "${KEY_NAME_BASE}_${sanitizeAccount(account)}"

    /**
     * Находит копию, учитывая прежние имена файлов.
     *
     * Раньше копия называлась просто `personal-safe-backup.bin`. Потом имя стало
     * включать аккаунт, и старые копии перестали находиться: приложение показывало
     * «копий нет». Здесь перебираем все известные имена и берём самый свежий файл.
     */
    fun findBackupAny(token: String, account: String? = null): DriveFile? {
        val candidates = buildList {
            add(backupName(account))
            add(FILE_NAME)
            if (!account.isNullOrBlank()) {
                // Старые копии могли лежать под именем с другим написанием аккаунта.
                add(legacyAccountName(account))
            }
        }.distinct()
        return findNewest(token, candidates)
    }

    /** Ключ шифрования, с учётом прежнего имени файла. */
    fun findKeyAny(token: String, account: String? = null): DriveFile? =
        findAllKeys(token, account).firstOrNull()

    /**
     * Все файлы ключей, которые могут подойти.
     *
     * Ключей может оказаться несколько: например, после обновления устройство
     * успело создать новый. Перебираем их от свежего к старому — иначе копия,
     * зашифрованная прежним ключом, осталась бы нечитаемой.
     */
    fun findAllKeys(token: String, account: String? = null): List<DriveFile> {
        val names = listOf(keyName(account), KEY_NAME).distinct()
        val json = JSONObject(get(token, listUrl()))
        val files = json.optJSONArray("files") ?: JSONArray()
        return (0 until files.length())
            .mapNotNull { files.optJSONObject(it) }
            .map { toFile(it) }
            .filter { it.name in names }
            .sortedByDescending { it.modifiedTime ?: "" }
    }

    /** Предыдущая версия копии, с учётом прежних имён. */
    fun findPreviousAny(token: String, account: String? = null): DriveFile? {
        val candidates = buildList {
            add(previousName(account))
            add(PREVIOUS_NAME)
        }.distinct()
        return findNewest(token, candidates)
    }

    private fun legacyAccountName(account: String, base: String = FILE_NAME_BASE): String =
        "${base}_${sanitizeAccount(account)}"

    private fun findNewest(token: String, names: List<String>): DriveFile? {
        val json = JSONObject(get(token, listUrl()))
        val files = json.optJSONArray("files") ?: JSONArray()
        return (0 until files.length())
            .mapNotNull { files.optJSONObject(it) }
            .map { toFile(it) }
            .filter { it.name in names }
            .maxByOrNull { it.modifiedTime ?: "" }
    }

    private fun sanitizeAccount(account: String): String =
        account.trim().lowercase().replace(Regex("[^a-z0-9._-]"), "_").take(40)

    fun find(token: String, name: String): DriveFile? {
        val json = JSONObject(get(token, listUrl()))
        val files = json.optJSONArray("files") ?: JSONArray()
        // Файла с этим именем быть не должно больше одного, но если есть — берём свежий.
        // Время в формате RFC 3339, поэтому сравниваем как строки и не просим сортировку у Google.
        return (0 until files.length())
            .mapNotNull { files.optJSONObject(it) }
            .map { toFile(it) }
            .filter { it.name == name }
            .maxByOrNull { it.modifiedTime ?: "" }
    }

    fun uploadBackup(token: String, bytes: ByteArray, existingId: String?): DriveFile =
        upload(token, backupName(), bytes, existingId)

    fun uploadKey(token: String, bytes: ByteArray, existingId: String?): DriveFile =
        upload(token, KEY_NAME, bytes, existingId)

    /**
     * Загружает копию, предыдущую версию сохраняя отдельно.
     *
     * Старая копия не пропадает: её можно восстановить, если новая оказалась хуже.
     */
    fun uploadBackupWithHistory(token: String, bytes: ByteArray, existingId: String?, previousId: String?): DriveFile {
        // Прежнюю копию сохраняем под другим именем, чтобы был откат.
        if (existingId != null) {
            runCatching {
                val old = download(token, existingId)
                upload(token, previousName(), old, previousId)
            }
        }
        return upload(token, backupName(), bytes, existingId)
    }

    fun upload(token: String, name: String, bytes: ByteArray, existingId: String?): DriveFile {
        val media = bytes.toRequestBody(OCTET_STREAM)
        return if (existingId == null) {
            val metadata = JSONObject()
                .put("name", name)
                .put("parents", JSONArray().put("appDataFolder"))
                .toString()
                .toRequestBody(JSON)
            val multipart = MultipartBody.Builder()
                .setType(MultipartBody.FORM)
                .addFormDataPart("metadata", null, metadata)
                .addFormDataPart("file", name, media)
                .build()
            val request = Request.Builder()
                .url("$UPLOAD?uploadType=multipart&fields=id,name,modifiedTime")
                .header("Authorization", "Bearer $token")
                .post(multipart)
                .build()
            toFile(JSONObject(execute(request, "не удалось сохранить копию в Google Drive")))
        } else {
            val request = Request.Builder()
                .url("$UPLOAD/$existingId?uploadType=media&fields=id,name,modifiedTime")
                .header("Authorization", "Bearer $token")
                .patch(media)
                .build()
            toFile(JSONObject(execute(request, "не удалось обновить копию в Google Drive")))
        }
    }

    fun download(token: String, id: String): ByteArray {
        val request = Request.Builder()
            .url("$FILES/$id?alt=media")
            .header("Authorization", "Bearer $token")
            .get()
            .build()
        http.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw IOException(DriveErrors.describe(response.code, response.body?.string().orEmpty(), "не удалось скачать копию"))
            }
            return response.body?.bytes() ?: throw IOException("Google Drive вернул пустой файл")
        }
    }

    private fun get(token: String, url: String): String {
        val request = Request.Builder()
            .url(url)
            .header("Authorization", "Bearer $token")
            .get()
            .build()
        return execute(request, "не удалось получить список копий")
    }

    private fun execute(request: Request, what: String): String =
        http.newCall(request).execute().use { response ->
            val text = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                throw IOException(DriveErrors.describe(response.code, text, what))
            }
            text
        }

    private fun toFile(json: JSONObject) = DriveFile(
        id = json.optString("id"),
        name = json.optString("name"),
        modifiedTime = json.optString("modifiedTime").ifBlank { null },
    )

    companion object {
        const val FILE_NAME_BASE = "personal-safe-backup.bin"
        const val PREVIOUS_NAME_BASE = "personal-safe-backup.prev.bin"

        /** Ключ шифрования автоматической копии. Лежит в той же скрытой папке приложения. */
        const val KEY_NAME_BASE = "personal-safe-backup.key"

        /** Имя файла копии по умолчанию (без привязки к аккаунту). */
        const val FILE_NAME = FILE_NAME_BASE
        const val PREVIOUS_NAME = PREVIOUS_NAME_BASE
        const val KEY_NAME = KEY_NAME_BASE

        /**
         * Имена, под которыми лежат копии, сделанные до 2.16.
         *
         * Их обязательно продолжать искать: иначе после обновления приложение
         * сообщает «копий нет», хотя копия никуда не делась.
         */
        const val NAME_BACKUP = FILE_NAME_BASE
        const val NAME_BACKUP_PREV = PREVIOUS_NAME_BASE
        const val NAME_KEY = KEY_NAME_BASE

        /**
         * Список файлов в скрытой папке приложения. В Drive API v3 она называется
         * `appDataFolder`: старые написания `appdata` и `appfolder` из v2 отвергаются
         * с ошибкой 400 «Invalid Value».
         */
        fun listUrl(): String = "$FILES?spaces=appDataFolder&fields=files(id,name,modifiedTime)"

        private const val FILES = "https://www.googleapis.com/drive/v3/files"
        private const val UPLOAD = "https://www.googleapis.com/upload/drive/v3/files"
        private val JSON = "application/json".toMediaType()
        private val OCTET_STREAM = "application/octet-stream".toMediaType()
    }
}
