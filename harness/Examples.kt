/*
 * Examples.kt — три офлайн-примера (без ключа к API), от простого к сложному.
 * Запускаются через  ./run.sh ex1 | ex2 | ex3   (или см. README.md).
 */

// ===========================================================================
// Шаг 1. Самый голый harness: цикл + хранение истории. Инструментов ещё нет.
//
// Что важно увидеть:
//   • Модель СТАТЕЛЕСНА — ничего не помнит между вызовами.
//   • Память диалога живёт в harness, в списке messages.
//   • Каждый ход harness присылает модели ВСЮ историю заново.
// ===========================================================================
fun ex1() {
    // "Модель" просто отдаёт два заготовленных ответа по очереди.
    // Оба со stopReason="end_turn" (по умолчанию) → цикл делает ровно одну итерацию.
    val model = scriptedModel(listOf(
        ModelResponse(listOf(TextBlock("Привет! Я модель, живущая внутри harness."))),
        ModelResponse(listOf(TextBlock("Ты спрашивал, кто я. Я это 'помню' только потому, " +
            "что harness прислал мне всю историю целиком."))),
    ))

    println("=== Ход 1 ===")
    val messages = mutableListOf(Message("user", listOf(TextBlock("Привет, кто ты?"))))
    runAgent(model, messages)

    println("\n=== Ход 2 (тот же диалог) ===")
    // Чтобы продолжить, harness просто ДОПИСЫВАЕТ сообщение пользователя и снова
    // крутит цикл. Модель получит и старые сообщения тоже.
    messages.add(Message("user", listOf(TextBlock("Что ты обо мне помнишь?"))))
    runAgent(model, messages)

    println("\n=== Вся история, которую хранит harness ===")
    for (m in messages) {
        val text = m.content.filterIsInstance<TextBlock>().joinToString(" ") { it.text }
        println("  [${m.role}] $text")
    }
}

// ===========================================================================
// Шаг 2. Инструменты (tool use) — сердце любого агента.
//
// Модель НЕ умеет считать сама. Она умеет только СКАЗАТЬ "вызови calculator".
// Реально выполняет инструмент — harness. Полный круг:
//   1. Пользователь: "Сколько будет 23 * 19?"
//   2. Модель  → tool_use: calculator(a=23, op='*', b=19)
//   3. Harness → РЕАЛЬНО считает calculator(...) = 437
//   4. Harness → возвращает модели ToolResultBlock "437"
//   5. Модель  → end_turn, текст "Результат: 437"
//
// Цикл runAgent() тот же, что в шаге 1. Добавились tools (что модель ВИДИТ)
// и toolFns (чем harness ВЫПОЛНЯЕТ).
// ===========================================================================
fun ex2() {
    val model = ruleModel()
    val tools = listOf(CALCULATOR_TOOL)              // описания-схемы: их видит модель
    val toolFns = mapOf("calculator" to calculator)  // реализации: их выполняет harness

    val messages = mutableListOf(Message("user", listOf(TextBlock("Сколько будет 23 * 19?"))))
    runAgent(model, messages, tools, toolFns)

    println("\n=== Внутренняя история (заметь блоки ToolUseBlock и ToolResultBlock) ===")
    for (m in messages) println("  [${m.role}] ${m.content}")
}

// ===========================================================================
// Шаг 3. Краевые случаи (edge cases) — то, ради чего harness сложнее, чем кажется.
// Шесть характерных ситуаций на scriptedModel (она задаёт ЛЮБОЙ ответ модели).
// ===========================================================================
private fun scenario(title: String) {
    println("\n" + "=".repeat(70))
    println("КЕЙС: $title")
    println("=".repeat(70))
}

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
        maxIterations = 3,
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
