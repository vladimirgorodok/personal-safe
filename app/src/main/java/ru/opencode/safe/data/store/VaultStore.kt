package ru.opencode.safe.data.store

import org.json.JSONObject
import ru.opencode.safe.data.crypto.KeystoreCrypto
import ru.opencode.safe.data.model.VaultData
import java.io.File

/**
 * Постоянное хранилище сейфа: один зашифрованный JSON-файл.
 * Пароли/токены лежат на диске только в зашифрованном виде.
 */
class VaultStore(
    private val file: File,
    private val crypto: KeystoreCrypto,
) {

    /**
     * Что удалось прочитать из файла сейфа.
     *
     * Различать «файла нет» и «файл не расшифровался» обязательно: раньше оба случая
     * возвращали пустой сейф, и пустой сейф тут же записывался поверх исходного файла —
     * так одна ошибка расшифровки стирала все секреты устройства.
     */
    sealed interface LoadResult {
        /** Файла ещё нет — чистая установка. */
        data object Absent : LoadResult

        /** Файл прочитан и разобран. */
        data class Loaded(val data: VaultData) : LoadResult

        /** Файл есть, но прочитать его не удалось. Данные на диске не тронуты. */
        data class Damaged(val reason: String) : LoadResult
    }

    fun load(): LoadResult {
        val text = try {
            crypto.readText(file) ?: return LoadResult.Absent
        } catch (e: Exception) {
            return LoadResult.Damaged(e.message ?: "не удалось расшифровать файл сейфа")
        }
        return try {
            LoadResult.Loaded(VaultData.fromJson(JSONObject(text)))
        } catch (e: Exception) {
            LoadResult.Damaged(e.message ?: "файл сейфа повреждён")
        }
    }

    /** Создавался ли сейф на этом устройстве хоть раз: отличает чистую установку от пустого сейфа. */
    fun exists(): Boolean = file.exists()

    fun save(data: VaultData) {
        crypto.writeText(file, data.toJson().toString())
    }

    fun reset() {
        if (file.exists()) file.delete()
    }
}
