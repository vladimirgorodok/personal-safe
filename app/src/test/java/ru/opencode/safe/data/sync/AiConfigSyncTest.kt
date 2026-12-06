package ru.opencode.safe.data.sync

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.opencode.safe.data.model.AiConfig
import ru.opencode.safe.data.model.Category
import ru.opencode.safe.data.model.VaultData

/**
 * Настройки ИИ в сейфе.
 *
 * Раньше настройки агента (провайдер, ключ, модель) хранились только локально
 * и не переезжали вместе с сейфом: на новом устройстве приходилось вводить ключ
 * заново, хотя всё остальное восстанавливалось из копии.
 */
class AiConfigSyncTest {

    private fun config(key: String, model: String = "qwen/qwen3.8-27b") = AiConfig(
        providerId = "groq",
        providerName = "Groq",
        baseUrl = "https://api.groq.com/openai/v1",
        apiKey = key,
        model = model,
    )

    private fun snapshot(deviceId: String, ai: AiConfig, aiUpdatedAt: Long): SyncSnapshot =
        VaultMerger.snapshotOf(
            VaultData(
                categories = listOf(Category(id = "cat-1", name = "Токены")),
                ai = ai,
                aiUpdatedAt = aiUpdatedAt,
            ),
            deviceId = deviceId,
            revision = 1,
            deletedCategories = emptySet(),
        )

    @Test
    fun `настройки ИИ попадают в снимок`() {
        val snap = snapshot("phone", config("gsk_key"), 100)
        assertNotNull(snap.ai)
        assertEquals(100, snap.aiUpdatedAt)
        assertEquals("gsk_key", snap.ai?.optString("apiKey"))
    }

    @Test
    fun `настройки ИИ переживают сериализацию`() {
        val original = snapshot("phone", config("gsk_key", "llama-3.3-70b"), 123)
        val restored = VaultMerger.fromJson(VaultMerger.toJson(original))

        assertEquals(123, restored.aiUpdatedAt)
        assertEquals("gsk_key", restored.ai?.optString("apiKey"))
        assertEquals("llama-3.3-70b", restored.ai?.optString("model"))
    }

    @Test
    fun `более свежие настройки побеждают при слиянии`() {
        val local = snapshot("phone", config("старый_ключ"), aiUpdatedAt = 100)
        val remote = snapshot("tablet", config("новый_ключ"), aiUpdatedAt = 200)

        val merged = VaultMerger.merge(local, remote)

        assertEquals("новый_ключ", merged.ai?.optString("apiKey"))
        assertEquals(200, merged.aiUpdatedAt)
    }

    @Test
    fun `свои более свежие настройки не затираются`() {
        val local = snapshot("phone", config("мой_ключ"), aiUpdatedAt = 300)
        val remote = snapshot("tablet", config("чужой_ключ"), aiUpdatedAt = 200)

        val merged = VaultMerger.merge(local, remote)

        assertEquals("мой_ключ", merged.ai?.optString("apiKey"))
    }

    @Test
    fun `настройки применяются к сейфу`() {
        val local = snapshot("phone", config("старый"), aiUpdatedAt = 100)
        val remote = snapshot("tablet", config("новый", "другая-модель"), aiUpdatedAt = 200)
        val merged = VaultMerger.merge(local, remote)

        val applied = VaultMerger.apply(VaultData(ai = config("старый"), aiUpdatedAt = 100), merged)

        assertEquals("новый", applied.ai.apiKey)
        assertEquals("другая-модель", applied.ai.model)
        assertEquals(200, applied.aiUpdatedAt)
    }

    @Test
    fun `пустые настройки не затирают существующие`() {
        val local = snapshot("phone", config("мой_ключ"), aiUpdatedAt = 100)
        val remote = snapshot("tablet", AiConfig(), aiUpdatedAt = 0)

        val merged = VaultMerger.merge(local, remote)

        assertEquals("мой_ключ", merged.ai?.optString("apiKey"))
    }

    @Test
    fun `пустые настройки не затирают рабочий ключ`() {
        val local = snapshot("phone", config("мой_ключ"), aiUpdatedAt = 100)
        // На планшете ключ ещё не вводили, но время настройки «свежее».
        val remote = snapshot("tablet", AiConfig(), aiUpdatedAt = 999)

        val merged = VaultMerger.merge(local, remote)
        val applied = VaultMerger.apply(VaultData(ai = config("мой_ключ"), aiUpdatedAt = 100), merged)

        assertEquals("мой_ключ", applied.ai.apiKey)
    }

    @Test
    fun `настройки ИИ едут вместе с сейфом в файле`() {
        val data = VaultData(
            categories = listOf(Category(id = "cat-1", name = "Токены")),
            ai = config("gsk_secret"),
            aiUpdatedAt = 555,
        )
        val restored = VaultData.fromJson(data.toJson())

        assertEquals("gsk_secret", restored.ai.apiKey)
        assertEquals(555, restored.aiUpdatedAt)
    }
}
