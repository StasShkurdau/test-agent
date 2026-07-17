/*
 * Harness.kt — ЭТО И ЕСТЬ HARNESS.
 *
 * Вся суть "обвязки" (harness) вокруг LLM умещается в одну функцию runAgent().
 * Модель сама по себе умеет ровно одно: получить историю сообщений и вернуть
 * ОДИН ответ — либо текст ("я закончил"), либо просьбу "вызови вот этот инструмент".
 * Модель НЕ хранит состояние, НЕ выполняет инструменты, НЕ решает, когда остановиться.
 *
 * Всё это делает harness:
 *   1. хранит историю диалога (messages) и присылает её модели целиком каждый раз;
 *   2. смотрит на stopReason — причину, по которой модель остановилась;
 *   3. если модель попросила инструмент — РЕАЛЬНО его выполняет и возвращает результат;
 *   4. решает, когда цикл закончен, и ставит предохранитель от бесконечного цикла.
 *
 * Типы блоков ниже 1-в-1 повторяют Anthropic Messages API, поэтому один и тот же
 * runAgent() работает и с игрушечной моделью (FakeModel.kt), и с настоящим Claude
 * (Ex4RealClaude.kt). В этом весь смысл: harness не зависит от модели.
 */

// ---------------------------------------------------------------------------
// Модель данных (формат Anthropic API)
// ---------------------------------------------------------------------------

/** Блок контента внутри сообщения или ответа. */
sealed interface Block

/** Обычный текст. */
data class TextBlock(val text: String) : Block

/** Просьба модели вызвать инструмент. Модель ГЕНЕРИРУЕТ такой блок, но не выполняет его. */
data class ToolUseBlock(val id: String, val name: String, val input: Map<String, Any?>) : Block

/** Результат выполнения инструмента. Его создаёт harness и возвращает модели. */
data class ToolResultBlock(val toolUseId: String, val content: String, val isError: Boolean = false) : Block

/** Одно сообщение диалога: роль (user/assistant) + список блоков. */
data class Message(val role: String, val content: List<Block>)

/** Ответ модели: блоки + причина остановки (end_turn | tool_use | max_tokens). */
data class ModelResponse(val content: List<Block>, val stopReason: String = "end_turn")

/** Описание инструмента — то, что ВИДИТ модель (JSON-схема). */
data class Tool(val name: String, val description: String, val inputSchema: Map<String, Any?>)

/** Модель — это просто функция (история, инструменты) -> ответ. */
typealias Model = (messages: List<Message>, tools: List<Tool>) -> ModelResponse

/** Реализация инструмента — функция (аргументы) -> строка-результат. Может бросить исключение. */
typealias ToolFn = (args: Map<String, Any?>) -> String

// ---------------------------------------------------------------------------
// Сам цикл-harness
// ---------------------------------------------------------------------------

/**
 * Крутит агентный цикл, пока модель не скажет «я закончил» (или пока не сработает
 * предохранитель по числу итераций).
 *
 * messages МУТИРУЕТСЯ по ходу — harness дописывает в него и ответы ассистента,
 * и результаты инструментов. Именно здесь живёт "память" диалога.
 */
fun runAgent(
    model: Model,
    messages: MutableList<Message>,
    tools: List<Tool> = emptyList(),           // что модель ВИДИТ
    toolFns: Map<String, ToolFn> = emptyMap(), // чем harness ВЫПОЛНЯЕТ
    maxIterations: Int = 10,                   // предохранитель от бесконечного цикла
    verbose: Boolean = true,
): List<Message> {
    for (iteration in 1..maxIterations) {
        if (verbose) println("\n── итерация $iteration: harness отправляет модели ${messages.size} сообщений ──")

        // (1) Спрашиваем модель. Она получает ВСЮ историю — потому что сама ничего не помнит.
        val resp = model(messages, tools)

        // (2) Ответ ассистента ВСЕГДА кладём в историю — включая блоки tool_use.
        //     Иначе на следующей итерации модель не поймёт, к какому своему запросу
        //     относится результат инструмента.
        messages.add(Message("assistant", resp.content))
        if (verbose) resp.content.filterIsInstance<TextBlock>().forEach { println("  assistant: ${it.text}") }

        // (3) Разбираем причину остановки — это развилка всего harness.
        when (resp.stopReason) {
            "end_turn" -> {
                if (verbose) println("  stopReason=end_turn → модель закончила, выходим из цикла")
                return messages
            }
            "max_tokens" -> {
                // Ответ ОБРЕЗАН по лимиту токенов — модель не договорила.
                // Реальный harness тут либо просит продолжить, либо поднимает maxTokens.
                if (verbose) println("  stopReason=max_tokens → ответ обрезан, модель не закончила мысль!")
                return messages
            }
            "tool_use" -> {
                // (4) Модель попросила один или НЕСКОЛЬКО инструментов. Выполняем все.
                val results = resp.content.filterIsInstance<ToolUseBlock>()
                    .map { dispatch(it, toolFns, verbose) }
                // (5) ВСЕ результаты возвращаем модели ОДНИМ user-сообщением.
                //     Дробить на несколько сообщений нельзя — API этого не любит,
                //     и модель "разучивается" вызывать инструменты параллельно.
                messages.add(Message("user", results))
                // ...и снова к модели — пусть посмотрит на результаты.
            }
            else -> error("неизвестный stopReason: ${resp.stopReason}")
        }
    }

    // (6) Предохранитель. Без него «зациклившаяся» модель ходила бы вечно.
    if (verbose) println("\n!! достигнут предел maxIterations=$maxIterations — принудительно останавливаемся")
    return messages
}

/**
 * Выполняет ОДИН запрос инструмента и возвращает блок ToolResultBlock.
 * Ключевой принцип: что бы ни случилось, harness НЕ падает, а возвращает модели
 * осмысленный результат (в т.ч. текст ошибки). Модель тогда исправляется сама.
 */
fun dispatch(toolUse: ToolUseBlock, toolFns: Map<String, ToolFn>, verbose: Boolean): ToolResultBlock {
    if (verbose) println("  → модель просит инструмент: ${toolUse.name}(${toolUse.input})")

    // Краевой случай A: модель выдумала инструмент, которого нет.
    val fn = toolFns[toolUse.name]
    if (fn == null) {
        val msg = "Ошибка: инструмент '${toolUse.name}' не зарегистрирован. Доступны: ${toolFns.keys}"
        if (verbose) println("    ⚠  $msg")
        return ToolResultBlock(toolUse.id, msg, isError = true)
    }

    return try {
        // Краевые случаи B и C: инструмент бросает исключение (деление на 0) или
        // ему не хватило аргументов — оба перехватываем ниже.
        val output = fn(toolUse.input)
        if (verbose) println("    ✓ результат: $output")
        ToolResultBlock(toolUse.id, output)
    } catch (e: Exception) {
        // НЕ роняем весь агент — отдаём ошибку модели как обычный результат.
        val msg = "Инструмент ${toolUse.name} упал: ${e::class.simpleName}: ${e.message}"
        if (verbose) println("    ⚠  $msg")
        ToolResultBlock(toolUse.id, msg, isError = true)
    }
}
