package ru.opencode.safe.data.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.opencode.safe.data.model.CategoryType
import ru.opencode.safe.data.model.SecretField

/**
 * Сценарий «анализ → сохранение»: правки пользователя на экране анализа должны
 * попасть в сейф. Раньше секрет собирался из ответа агента, и примечание (а также
 * название и описание) молча терялись.
 */
class AnalysisDraftTest {

    @Test
    fun `пользовательский текст важнее ответа агента`() {
        assertEquals("Мой токен", AnalysisDraftMerger.text("Мой токен", "Токен GitHub"))
    }

    @Test
    fun `пустой пользовательский текст берётся у агента`() {
        assertEquals("Токен GitHub", AnalysisDraftMerger.text("   ", "Токен GitHub"))
    }

    @Test
    fun `оба пустые — пусто`() {
        assertEquals("", AnalysisDraftMerger.text("", ""))
    }

    @Test
    fun `поля из черновика идут первыми и не дублируются`() {
        val draft = listOf(
            SecretField("Срок действия", "12/28"),
            SecretField("CVV/CVC", "123"),
        )
        val fromAgent = listOf(
            SecretField("Срок действия", "01/30"),
            SecretField("Банк", "Сбербанк"),
        )

        val merged = AnalysisDraftMerger.fields(draft, fromAgent)

        assertEquals(3, merged.size)
        assertEquals("Срок действия" to "12/28", merged[0].label to merged[0].value)
        assertEquals("CVV/CVC" to "123", merged[1].label to merged[1].value)
        assertEquals("Банк" to "Сбербанк", merged[2].label to merged[2].value)
    }

    @Test
    fun `поля черновика без значения всё равно сохраняются`() {
        // Пустая подпись без значения — мусор; подпись без значения, но заполненная
        // пользователем, попадать должна.
        val merged = AnalysisDraftMerger.fields(
            draft = listOf(SecretField("Держатель", "IVAN IVANOV"), SecretField("", "")),
            fromAgent = emptyList(),
        )
        assertEquals(1, merged.size)
        assertEquals("Держатель", merged.first().label)
    }

    @Test
    fun `поля агента без значения отбрасываются`() {
        val merged = AnalysisDraftMerger.fields(
            draft = emptyList(),
            fromAgent = listOf(SecretField("PIN", ""), SecretField("Банк", "Сбербанк")),
        )
        assertEquals(1, merged.size)
        assertEquals("Банк", merged.first().label)
    }

    @Test
    fun `одинаковые подписи в разном регистре не дублируются`() {
        val merged = AnalysisDraftMerger.fields(
            draft = listOf(SecretField("срок действия", "12/28")),
            fromAgent = listOf(SecretField("Срок действия", "01/30")),
        )
        assertEquals(1, merged.size)
    }

    @Test
    fun `черновик собирается из результата агента`() {
        val result = AgentResult(
            type = CategoryType.BANK_CARD,
            categoryName = "Карты",
            matchedCategoryId = null,
            isNewCategory = true,
            title = "Карта Сбербанк",
            value = "4276",
            description = "Банковская карта",
            note = "",
            brandName = "Сбербанк",
            brandDomain = "sberbank.ru",
            detailedInfo = "",
            links = emptyList(),
            confidence = 0.9f,
            source = AgentSource.AI,
            fields = listOf(SecretField("Срок действия", "12/28")),
        )

        val draft = AnalysisDraftMerger.fromResult(result)

        assertEquals("Карта Сбербанк", draft.title)
        assertEquals("Банковская карта", draft.description)
        assertEquals(1, draft.fields.size)
        assertTrue(draft.note.isEmpty())
    }
}
