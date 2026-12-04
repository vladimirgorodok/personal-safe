package ru.opencode.safe.data.sync

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.opencode.safe.data.model.Category
import ru.opencode.safe.data.model.CategoryType
import ru.opencode.safe.data.model.Secret
import ru.opencode.safe.data.model.VaultData

/**
 * Слияние сейфов двух устройств.
 *
 * Раньше копия перезаписывалась целиком: правка на телефоне терялась, если на
 * планшете кто-то сохранил копию позже.
 */
class VaultMergerTest {

    private fun secret(id: String, title: String, updatedAt: Long, categoryId: String = "cat-1") = Secret(
        id = id,
        categoryId = categoryId,
        type = CategoryType.TOKEN,
        title = title,
        value = "value-$id",
        updatedAt = updatedAt,
        createdAt = updatedAt,
    )

    private fun snapshot(
        deviceId: String,
        secrets: List<Secret>,
        revision: Long = 1,
        deletedCategories: Set<String> = emptySet(),
    ): SyncSnapshot {
        val data = VaultData(
            categories = listOf(Category(id = "cat-1", name = "Токены")),
            secrets = secrets,
            revision = revision,
            deletedCategories = deletedCategories,
        )
        return VaultMerger.snapshotOf(data, deviceId, revision, deletedCategories)
    }

    @Test
    fun `более свежая запись побеждает`() {
        val local = snapshot("phone", listOf(secret("s1", "Старый", 100)))
        val remote = snapshot("tablet", listOf(secret("s1", "Новый", 200)))

        val merged = VaultMerger.merge(local, remote)

        val applied = VaultMerger.apply(
            VaultData(categories = listOf(Category(id = "cat-1", name = "Токены"))),
            merged,
        )
        assertEquals("Новый", applied.secrets.first().title)
    }

    @Test
    fun `изменения с разных устройств не затирают друг друга`() {
        val local = snapshot("phone", listOf(secret("s1", "На телефоне", 100)))
        val remote = snapshot("tablet", listOf(secret("s2", "На планшете", 150)))

        val merged = VaultMerger.merge(local, remote)

        val applied = VaultMerger.apply(
            VaultData(categories = listOf(Category(id = "cat-1", name = "Токены"))),
            merged,
        )
        assertEquals(2, applied.secrets.size)
        assertTrue(applied.secrets.any { it.title == "На телефоне" })
        assertTrue(applied.secrets.any { it.title == "На планшете" })
    }

    @Test
    fun `удалённая на другом устройстве запись не воскресает`() {
        val local = snapshot("phone", emptyList(), deletedCategories = emptySet())
        val remote = snapshot("tablet", listOf(secret("s1", "Удалённая", 100)))
        // На телефоне запись удалена — осталось надгробье.
        val localWithTombstone = local.copy(
            secrets = mapOf(
                "s1" to SyncRecord("s1", updatedAt = 200, deleted = true, payload = null),
            ),
        )

        val merged = VaultMerger.merge(localWithTombstone, remote)

        val applied = VaultMerger.apply(VaultData(categories = listOf(Category(id = "cat-1", name = "Токены"))), merged)
        assertTrue("удалённая запись не должна вернуться", applied.secrets.none { it.id == "s1" })
    }

    @Test
    fun `одинаковое время изменения даёт конфликт`() {
        val local = snapshot("phone", listOf(secret("s1", "Версия с телефона", 100)))
        val remote = snapshot("tablet", listOf(secret("s1", "Версия с планшета", 100)))

        val merged = VaultMerger.merge(local, remote)

        assertEquals(1, merged.conflicts.size)
        assertEquals("s1", merged.conflicts.first().id)
    }

    @Test
    fun `при одинаковом времени и одинаковых данных конфликта нет`() {
        val local = snapshot("phone", listOf(secret("s1", "Одинаково", 100)))
        val remote = snapshot("tablet", listOf(secret("s1", "Одинаково", 100)))

        val merged = VaultMerger.merge(local, remote)

        assertTrue(merged.conflicts.isEmpty())
    }

    @Test
    fun `конфликт разрешается выбором версии`() {
        val local = snapshot("phone", listOf(secret("s1", "Версия с телефона", 100)))
        val remote = snapshot("tablet", listOf(secret("s1", "Версия с планшета", 100)))
        val merged = VaultMerger.merge(local, remote)
        val conflict = merged.conflicts.first()

        val chosen = merged.copy(
            secrets = merged.secrets.toMutableMap().apply { put(conflict.id, conflict.remote) },
        )
        val applied = VaultMerger.apply(
            VaultData(categories = listOf(Category(id = "cat-1", name = "Токены"))),
            chosen,
        )
        assertEquals("Версия с планшета", applied.secrets.first().title)
    }

    @Test
    fun `снимок переживает сериализацию`() {
        val original = snapshot("phone", listOf(secret("s1", "Запись", 100), secret("s2", "Ещё", 200)))

        val json = VaultMerger.toJson(original)
        val restored = VaultMerger.fromJson(json)

        assertEquals(original.deviceId, restored.deviceId)
        assertEquals(original.revision, restored.revision)
        assertEquals(original.secrets.size, restored.secrets.size)
        assertEquals(2, restored.secretCount)
    }

    @Test
    fun `значения секрета не теряются при слиянии`() {
        val secret = Secret(
            id = "s1",
            categoryId = "cat-1",
            type = CategoryType.BANK_CARD,
            title = "Карта",
            value = "4276 3800 1234 5678",
            description = "Описание",
            note = "Примечание",
            fields = listOf(ru.opencode.safe.data.model.SecretField("Срок действия", "12/28")),
        )
        val original = VaultMerger.snapshotOf(
            VaultData(categories = listOf(Category(id = "cat-1", name = "Карты")), secrets = listOf(secret)),
            "phone",
            1,
            emptySet(),
        )

        val restored = VaultMerger.fromJson(VaultMerger.toJson(original))
        val applied = VaultMerger.apply(
            VaultData(categories = listOf(Category(id = "cat-1", name = "Карты"))),
            VaultMerger.merge(restored, restored),
        )

        val result = applied.secrets.first()
        assertEquals("4276 3800 1234 5678", result.value)
        assertEquals("Примечание", result.note)
        assertEquals("Описание", result.description)
        assertEquals(1, result.fields.size)
        assertEquals("12/28", result.fields.first().value)
    }

    @Test
    fun `удалённая категория не возвращается`() {
        val local = snapshot("phone", emptyList(), deletedCategories = setOf("cat-9"))
        val remote = snapshot("tablet", emptyList())

        val merged = VaultMerger.merge(local, remote)
        val applied = VaultMerger.apply(
            VaultData(categories = listOf(Category(id = "cat-9", name = "Удалённая"))),
            merged,
        )

        assertTrue(applied.categories.none { it.id == "cat-9" })
    }

    @Test
    fun `надгробье удаления сохраняется после слияния`() {
        // Запись удалена на планшете: после слияния надгробье должно остаться,
        // иначе копия с телефона вернула бы её обратно.
        val local = snapshot("phone", emptyList())
        val remote = snapshot("tablet", emptyList()).copy(
            secrets = mapOf(
                "s1" to SyncRecord("s1", updatedAt = 200, deleted = true, payload = null),
            ),
        )

        val merged = VaultMerger.merge(local, remote)
        val applied = VaultMerger.apply(
            VaultData(categories = listOf(Category(id = "cat-1", name = "Токены"))),
            merged,
        )

        assertTrue("надгробье должно сохраниться", applied.deletedSecrets.containsKey("s1"))
    }

    @Test
    fun `журнал изменений пополняется и обрезается`() {
        var log = emptyList<ChangeEntry>()
        repeat(250) { i ->
            log = ChangeLog.add(log, ChangeEntry.Action.ADDED, "Запись $i", "Телефон")
        }
        assertEquals(200, log.size)
        assertEquals("Запись 249", log.first().title)
    }

    @Test
    fun `изменения за период отбираются`() {
        val log = listOf(
            ChangeEntry("1", null, null, ChangeEntry.Action.ADDED, "Старое", "Телефон", 100),
            ChangeEntry("2", null, null, ChangeEntry.Action.ADDED, "Новое", "Планшет", 200),
        )
        assertEquals(1, ChangeLog.since(log, 150).size)
        assertEquals("Новое", ChangeLog.since(log, 150).first().title)
    }
}
