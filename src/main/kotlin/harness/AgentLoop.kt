/*
 * AgentLoop.kt — ЭТО И ЕСТЬ HARNESS.
 *
 * Вся суть "обвязки" (harness) вокруг LLM умещается в функцию runAgent().
 * Модель сама по себе умеет ровно одно: получить историю сообщений и вернуть
 * ОДИН ответ — либо текст ("я закончил"), либо просьбу "вызови вот этот инструмент".
 * Модель НЕ хранит состояние, НЕ выполняет инструменты, НЕ решает, когда остановиться.
 *
 * Всё это делает harness:
 *   1. хранит историю диалога (messages) и присылает модели её "окно"
 *      (contextView, см. ContextWindow.kt);
 *   2. смотрит на stopReason — причину, по которой модель остановилась;
 *   3. если модель попросила инструмент — проверяет ПРАВА (Permissions), РЕАЛЬНО
 *      выполняет его (с таймаутом) и обрезает слишком длинный вывод
 *      (dispatch, см. ToolDispatch.kt);
 *   4. ставит предохранители: maxIterations (бесконечный цикл), детектор повторов
 *      (модель долбит один и тот же вызов), таймаут (повисший инструмент);
 *   5. считает токены (observability) — видно, сколько "стоит" сессия.
 *
 * Типы блоков (пакет model) 1-в-1 повторяют Anthropic Messages API, поэтому один
 * и тот же runAgent() работает и с игрушечной моделью (llm/FakeModels.kt), и с
 * настоящим Claude (llm/ClaudeModel.kt). В этом весь смысл: harness не зависит
 * от модели.
 */
package harness

import model.Message
import model.Model
import model.TextBlock
import model.Tool
import model.ToolFn
import model.ToolResultBlock
import model.ToolUseBlock

/**
 * Крутит агентный цикл, пока модель не скажет «я закончил» (или пока не сработает
 * один из предохранителей).
 *
 * messages МУТИРУЕТСЯ по ходу — harness дописывает в него и ответы ассистента,
 * и результаты инструментов. Именно здесь живёт "память" диалога.
 */
fun runAgent(
    model: Model,
    messages: MutableList<Message>,
    tools: List<Tool> = emptyList(),           // что модель ВИДИТ
    toolFns: Map<String, ToolFn> = emptyMap(), // чем harness ВЫПОЛНЯЕТ
    config: HarnessConfig = HarnessConfig(),
): List<Message> {
    var totalIn = 0
    var totalOut = 0
    val callCounts = mutableMapOf<String, Int>() // подпись вызова -> сколько раз модель его просила

    for (iteration in 1..config.maxIterations) {
        // (0) Управление контекстом: модель получает не всю историю, а «окно».
        //     Канонический messages остаётся полным — обрезается только ВИД (см. contextView).
        val view = contextView(messages, config.maxHistoryMessages)
        if (config.verbose) {
            val count = if (view.size < messages.size) "${view.size} из ${messages.size}" else "${messages.size}"
            println("\n── итерация $iteration: harness отправляет модели $count сообщений ──")
        }

        // (1) Спрашиваем модель. Она получает историю — потому что сама ничего не помнит.
        //     Сбой самого вызова (сеть, API) не роняет harness: ретраи живут в адаптере
        //     (llm/ClaudeModel.kt), а здесь — последний рубеж, чтобы не потерять историю.
        val resp = try {
            model(view, tools)
        } catch (e: Exception) {
            if (config.verbose) println("  ✗ вызов модели упал: ${e.message} — останавливаемся, история цела")
            return messages
        }

        // Observability: считаем токены. Реальная модель присылает usage, фейковые — нет.
        // В проде на этой цифре строят cost cap — ещё один предохранитель, уже в деньгах.
        resp.usage?.let {
            totalIn += it.inputTokens
            totalOut += it.outputTokens
            if (config.verbose) println("  usage: +${it.inputTokens} in / +${it.outputTokens} out (всего: $totalIn in / $totalOut out)")
        }

        // (2) Ответ ассистента ВСЕГДА кладём в историю — включая блоки tool_use.
        //     Иначе на следующей итерации модель не поймёт, к какому своему запросу
        //     относится результат инструмента.
        messages.add(Message("assistant", resp.content))
        if (config.verbose) resp.content.filterIsInstance<TextBlock>().forEach { println("  assistant: ${it.text}") }

        // (3) Разбираем причину остановки — это развилка всего harness.
        when (resp.stopReason) {
            "end_turn" -> {
                if (config.verbose) println("  stopReason=end_turn → модель закончила, выходим из цикла")
                return messages
            }
            "max_tokens" -> {
                // Ответ ОБРЕЗАН по лимиту токенов — модель не договорила.
                // Реальный harness тут либо просит продолжить, либо повторяет с бОльшим maxTokens.
                if (config.verbose) println("  stopReason=max_tokens → ответ обрезан, модель не закончила мысль!")
                return messages
            }
            "tool_use" -> {
                // (4) Модель попросила один или НЕСКОЛЬКО инструментов. Выполняем все.
                val results = resp.content.filterIsInstance<ToolUseBlock>().map { call ->
                    // Предохранитель №2: детектор зацикливания. maxIterations поймает цикл
                    // ПОЗДНО (и дорого — каждый холостой круг стоит токенов); одинаковый
                    // вызов с теми же аргументами видно сразу.
                    val sig = "${call.name}:${call.input}"
                    val seen = callCounts.merge(sig, 1, Int::plus)!!
                    if (seen > config.maxRepeatedCalls) {
                        val msg = "Ошибка: это уже $seen-й одинаковый вызов ${call.name}(${call.input}). " +
                            "Смени аргументы/подход или дай финальный ответ."
                        if (config.verbose) println("  ⟳ детектор зацикливания: $msg")
                        ToolResultBlock(call.id, msg, isError = true)
                    } else {
                        dispatch(call, toolFns, config)
                    }
                }
                // (5) ВСЕ результаты возвращаем модели ОДНИМ user-сообщением.
                //     Дробить на несколько сообщений нельзя — API этого не любит,
                //     и модель "разучивается" вызывать инструменты параллельно.
                messages.add(Message("user", results))
                // ...и снова к модели — пусть посмотрит на результаты.
            }
            else -> {
                // Forward compatibility: у API появляются НОВЫЕ stopReason (refusal,
                // pause_turn, stop_sequence...). Незнакомое значение — не повод падать:
                // логируем и мягко останавливаемся. (Раньше тут был error() — и «harness
                // никогда не падает» нарушал сам harness.)
                if (config.verbose) println("  stopReason=${resp.stopReason} → harness такого не знает; останавливаемся БЕЗ падения")
                return messages
            }
        }
    }

    // (6) Предохранитель №1. Без него «зациклившаяся» модель ходила бы вечно.
    if (config.verbose) println("\n!! достигнут предел maxIterations=${config.maxIterations} — принудительно останавливаемся")
    return messages
}
