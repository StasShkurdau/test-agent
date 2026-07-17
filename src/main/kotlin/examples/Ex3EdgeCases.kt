/*
 * Ex3EdgeCases.kt — краевые случаи (edge cases) ядра: то, ради чего harness
 * сложнее, чем кажется. Шесть характерных ситуаций (A–F) на scriptedModel
 * (она задаёт ЛЮБОЙ ответ модели).
 * Офлайн (без ключа к API). Запуск: ./run.sh ex3
 */
package examples

import harness.HarnessConfig
import harness.runAgent
import llm.scriptedModel
import model.Message
import model.ModelResponse
import model.TextBlock
import model.ToolUseBlock
import tools.calculator

fun ex3() {
    val toolFns = mapOf("calculator" to calculator)

    // A. Модель выдумала инструмент, которого нет.
    //    Harness не падает — возвращает ошибку, модель исправляется.
    scenario("A. Несуществующий инструмент")
    runAgent(
        scriptedModel(listOf(
            ModelResponse(listOf(ToolUseBlock("c1", "weather", mapOf("city" to "Минск"))), stopReason = "tool_use"),
            ModelResponse(listOf(TextBlock("Понял, инструмента weather нет — отвечаю без него."))),
        )),
        mutableListOf(Message("user", listOf(TextBlock("Погода в Минске?")))),
        toolFns = toolFns,
    )

    // B. Инструмент существует, но падает во время работы (деление на ноль).
    //    Ошибка НЕ роняет агент: isError=true, модель узнаёт причину.
    scenario("B. Инструмент бросает исключение (1 / 0)")
    runAgent(
        scriptedModel(listOf(
            ModelResponse(listOf(ToolUseBlock("c1", "calculator", mapOf("a" to 1, "op" to "/", "b" to 0))), stopReason = "tool_use"),
            ModelResponse(listOf(TextBlock("На ноль делить нельзя — сообщаю пользователю."))),
        )),
        mutableListOf(Message("user", listOf(TextBlock("1 / 0?")))),
        toolFns = toolFns,
    )

    // C. Кривые аргументы: модель прислала не то, что ждёт функция (нет ключа 'b').
    //    calculator сам бросит IllegalArgumentException, harness перехватит.
    scenario("C. Неверные/неполные аргументы")
    runAgent(
        scriptedModel(listOf(
            ModelResponse(listOf(ToolUseBlock("c1", "calculator", mapOf("a" to 5, "op" to "+"))), stopReason = "tool_use"),
            ModelResponse(listOf(TextBlock("Не хватило аргумента b — переспрошу или добавлю сам."))),
        )),
        mutableListOf(Message("user", listOf(TextBlock("5 + ?")))),
        toolFns = toolFns,
    )

    // D. Параллельные вызовы: модель просит ДВА инструмента в одном ответе.
    //    Harness выполняет оба и возвращает ОБА результата одним user-сообщением.
    scenario("D. Несколько инструментов за один ход (параллельно)")
    runAgent(
        scriptedModel(listOf(
            ModelResponse(listOf(
                ToolUseBlock("c1", "calculator", mapOf("a" to 2, "op" to "*", "b" to 3)),
                ToolUseBlock("c2", "calculator", mapOf("a" to 10, "op" to "-", "b" to 4)),
            ), stopReason = "tool_use"),
            ModelResponse(listOf(TextBlock("Оба посчитаны: 6 и 6."))),
        )),
        mutableListOf(Message("user", listOf(TextBlock("Посчитай 2*3 и 10-4")))),
        toolFns = toolFns,
    )

    // E. Зацикливание: модель КАЖДЫЙ раз просит инструмент и никогда не заканчивает.
    //    Без предохранителя — бесконечный цикл (и бесконечные деньги на API).
    //    maxIterations спасает. Ставим 3, чтобы увидеть срабатывание быстро.
    scenario("E. Зациклившаяся модель → предохранитель maxIterations")
    runAgent(
        // сценарий из одного элемента — scriptedModel повторяет его вечно
        scriptedModel(listOf(
            ModelResponse(listOf(ToolUseBlock("c1", "calculator", mapOf("a" to 1, "op" to "+", "b" to 1))), stopReason = "tool_use"),
        )),
        mutableListOf(Message("user", listOf(TextBlock("зациклись")))),
        toolFns = toolFns,
        // maxRepeatedCalls поднят, чтобы увидеть именно предохранитель по итерациям;
        // «умный» детектор одинаковых вызовов показан отдельно в ex5, кейс I.
        config = HarnessConfig(maxIterations = 3, maxRepeatedCalls = 99),
    )

    // F. Обрезанный ответ: модель упёрлась в лимит токенов (stopReason=max_tokens).
    //    Мысль не закончена. Harness обязан это заметить, а не принять за готовый ответ.
    scenario("F. Ответ обрезан по лимиту токенов (max_tokens)")
    runAgent(
        scriptedModel(listOf(
            ModelResponse(listOf(TextBlock("Вот подробный план из десяти пунктов: 1) ... 2) ... 3")), stopReason = "max_tokens"),
        )),
        mutableListOf(Message("user", listOf(TextBlock("Дай очень длинный ответ")))),
        toolFns = toolFns,
    )

    println("\n" + "=".repeat(70))
    println("Итого: harness ни разу не упал. Любую беду он превращает в данные,")
    println("которые модель видит на следующей итерации и может обработать.")
    println("=".repeat(70))
}
