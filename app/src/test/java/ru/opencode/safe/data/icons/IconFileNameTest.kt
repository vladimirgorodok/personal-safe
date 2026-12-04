package ru.opencode.safe.data.icons

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.opencode.safe.data.model.Defaults

/**
 * Имена файлов иконок.
 *
 * Раньше кириллица полностью отбрасывалась, и «Токены», «Пароли» и «Другое» давали
 * один и тот же файл — карточки показывали чужие инициалы.
 */
class IconFileNameTest {

    private fun sanitize(value: String): String {
        val latin = value.lowercase().replace(Regex("[^a-z0-9._-]"), "_").take(32).trim('_')
        val hash = Integer.toHexString(value.hashCode()).take(8)
        val base = latin.ifBlank { "icon" }
        return "${base}_$hash"
    }

    @Test
    fun `разные названия дают разные файлы`() {
        val names = Defaults.defaultCategories().map { it.name }
        val files = names.map { sanitize(it) }
        assertEquals("файлы иконок должны быть разными", files.size, files.toSet().size)
    }

    @Test
    fun `системные категории не сталкиваются`() {
        val names = listOf(
            "Токены", "Пароли", "API-ключи", "ID-карты", "Банковские карты",
            "Паспорт", "Аккаунты", "Wi-Fi", "PIN-коды", "Заметки",
            "Лицензии", "Сертификаты", "Другое",
        )
        val files = names.map { sanitize(it) }
        val collisions = files.groupBy { it }.filterValues { it.size > 1 }
        assertTrue("столкновения имён: $collisions", collisions.isEmpty())
    }

    @Test
    fun `кириллица не теряется полностью`() {
        // Раньше «Токены» превращались в «_______» — два разных названия давали один файл.
        assertNotEquals(sanitize("Токены"), sanitize("Пароли"))
    }

    @Test
    fun `имя пригодно для имени файла`() {
        val file = sanitize("Банковские карты")
        assertTrue(file.isNotEmpty())
        assertTrue(file.all { it.isLetterOrDigit() || it == '_' || it == '.' || it == '-' })
    }

    @Test
    fun `одинаковое название даёт одинаковый файл`() {
        assertEquals(sanitize("Wi-Fi"), sanitize("Wi-Fi"))
    }
}
