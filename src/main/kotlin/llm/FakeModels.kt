/*
 * FakeModels.kt — игрушечные "модели" для примеров.
 *
 * Зачем фейковая модель? Чтобы увидеть механику harness БЕЗ ключа к API,
 * детерминированно и бесплатно. Форма ответов тут точно такая же, как у
 * настоящего Claude, поэтому один и тот же runAgent() работает и с ними,
 * и с реальным API (см. ClaudeModel.kt).
 */
package llm

import model.Model
import model.ModelResponse
import model.TextBlock
import model.ToolResultBlock
import model.ToolUseBlock

// ---------------------------------------------------------------------------
// Модель №1: scriptedModel — отдаёт заранее заданные ответы по порядку.
// Идеальна для демонстрации краевых случаев: поведение полностью под контролем.
// Когда сценарий кончился — повторяет последний ответ (удобно для "зацикливания").
// ---------------------------------------------------------------------------
fun scriptedModel(script: List<ModelResponse>): Model {
    var i = 0
    return { _, _ ->
        val resp = script[minOf(i, script.size - 1)]
        i++
        resp
    }
}

// ---------------------------------------------------------------------------
// Модель №2: ruleModel — по простым правилам РЕАГИРУЕТ на диалог.
// Никакого ИИ, но она честно "решает": ответить текстом или вызвать инструмент,
// и умеет использовать результат инструмента в финальном ответе.
// ---------------------------------------------------------------------------
fun ruleModel(): Model {
    var counter = 0
    val arithmetic = Regex("""(-?\d+)\s*([*+\-/])\s*(-?\d+)""")
    return { messages, tools ->
        val last = messages.last()

        // Случай 1: последнее сообщение — результат инструмента.
        // Значит harness уже посчитал, что мы просили. Формулируем финальный ответ.
        val toolResult = last.content.filterIsInstance<ToolResultBlock>().firstOrNull()
        if (toolResult != null) {
            ModelResponse(listOf(TextBlock("Готово. Результат вычисления: ${toolResult.content}.")))
        } else {
            // Случай 2: это вопрос пользователя.
            val userText = last.content.filterIsInstance<TextBlock>().joinToString(" ") { it.text }
            val match = arithmetic.find(userText)
            val hasCalc = tools.any { it.name == "calculator" }
            if (match != null && hasCalc) {
                val (a, op, b) = match.destructured
                counter++
                // Просим harness выполнить инструмент. stopReason = "tool_use".
                ModelResponse(
                    listOf(
                        TextBlock("Похоже на арифметику — посчитаю калькулятором."),
                        ToolUseBlock("call_$counter", "calculator", mapOf("a" to a.toInt(), "op" to op, "b" to b.toInt())),
                    ),
                    stopReason = "tool_use",
                )
            } else {
                // Случай 3: ничего не поняли — отвечаем текстом.
                ModelResponse(listOf(TextBlock("Я умею только считать выражения вида '23 * 19'.")))
            }
        }
    }
}
