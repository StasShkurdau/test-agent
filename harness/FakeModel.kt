/*
 * FakeModel.kt — игрушечные "модели" плюс инструмент для примеров.
 *
 * Зачем фейковая модель? Чтобы увидеть механику harness БЕЗ ключа к API,
 * детерминированно и бесплатно. Форма ответов тут точно такая же, как у
 * настоящего Claude, поэтому один и тот же runAgent() работает и с ними,
 * и с реальным API (см. Ex4RealClaude.kt).
 */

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

// ---------------------------------------------------------------------------
// Инструмент: калькулятор. Обычная функция (аргументы) -> строка.
// Harness вызовет её как calculator(toolUse.input). Функция сама достаёт нужные
// ключи из map и БРОСАЕТ исключение, если чего-то не хватает — это демонстрирует
// краевые случаи "кривые аргументы" и "инструмент упал".
// ---------------------------------------------------------------------------
val calculator: ToolFn = { args ->
    val a = (args["a"] ?: throw IllegalArgumentException("не хватает аргумента 'a'")) as Int
    val op = (args["op"] ?: throw IllegalArgumentException("не хватает аргумента 'op'")) as String
    val b = (args["b"] ?: throw IllegalArgumentException("не хватает аргумента 'b'")) as Int
    val result: Any = when (op) {
        "+" -> a + b
        "-" -> a - b
        "*" -> a * b
        "/" -> if (b == 0) throw ArithmeticException("деление на ноль") else a.toDouble() / b
        else -> throw IllegalArgumentException("неизвестная операция: $op")
    }
    result.toString()
}

/** Описание калькулятора для модели (JSON-схема, формат Anthropic API). */
val CALCULATOR_TOOL = Tool(
    name = "calculator",
    description = "Вычисляет a op b, где op — один из + - * /.",
    inputSchema = mapOf(
        "type" to "object",
        "properties" to mapOf(
            "a" to mapOf("type" to "integer", "description" to "первое число"),
            "op" to mapOf("type" to "string", "enum" to listOf("+", "-", "*", "/"), "description" to "операция"),
            "b" to mapOf("type" to "integer", "description" to "второе число"),
        ),
        "required" to listOf("a", "op", "b"),
    ),
)
