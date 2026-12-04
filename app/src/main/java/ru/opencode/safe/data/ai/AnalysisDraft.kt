package ru.opencode.safe.data.ai

import ru.opencode.safe.data.model.SecretField

/**
 * Черновик записи, собранный на экране «Анализ находки».
 *
 * Пользователь правит название, описание и примечание прямо на этом экране, поэтому
 * в сейф должны попасть именно его значения, а не то, что вернул агент.
 */
data class AnalysisDraft(
    val title: String = "",
    val description: String = "",
    val note: String = "",
    val fields: List<SecretField> = emptyList(),
)

/**
 * Слияние результата агента и правок пользователя.
 *
 * Раньше секрет собирался из ответа агента целиком, и всё, что пользователь дописал
 * на экране анализа (в том числе примечание), молча терялось. Теперь приоритет у
 * пользователя: его текст используется, если он что-то ввёл; иначе берётся то,
 * что нашёл агент.
 */
object AnalysisDraftMerger {

    /** Текст, который ввёл пользователь; если пусто — берём значение агента. */
    fun text(user: String, fromAgent: String): String =
        user.trim().ifBlank { fromAgent.trim() }

    /**
     * Поля записи: сначала то, что показано на экране (порядок и подписи — как ввели),
     * затем недостающие поля из ответа агента. Пустые строки отбрасываются.
     */
    fun fields(draft: List<SecretField>, fromAgent: List<SecretField>): List<SecretField> {
        val seen = mutableSetOf<String>()
        val out = ArrayList<SecretField>(draft.size + fromAgent.size)
        draft.forEach { field ->
            if (field.label.isBlank() && field.value.isBlank()) return@forEach
            val key = field.label.trim().lowercase()
            if (key.isNotEmpty() && !seen.add(key)) return@forEach
            out.add(field)
        }
        fromAgent.forEach { field ->
            if (field.value.isBlank()) return@forEach
            val key = field.label.trim().lowercase()
            if (key.isNotEmpty() && !seen.add(key)) return@forEach
            out.add(field)
        }
        return out
    }

    /** Собирает черновик из ответа агента — чтобы править его на экране. */
    fun fromResult(result: AgentResult): AnalysisDraft = AnalysisDraft(
        title = result.title,
        description = result.description,
        note = result.note,
        fields = result.fields,
    )
}
