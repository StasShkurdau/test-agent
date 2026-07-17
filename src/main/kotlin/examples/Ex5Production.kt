/*
 * Ex5Production.kt — продакшен-кейсы: то, что отличает демку от рабочего агента.
 * Семь ситуаций (G–M), тоже офлайн на scriptedModel. Ядро цикла НЕ менялось —
 * все механизмы живут в dispatch(), contextView() и предохранителях HarnessConfig.
 * Запуск: ./run.sh ex5   (ex4 занят реальным Claude, поэтому продакшен-кейсы
 * получили номер 5.)
 */
package examples

import harness.Decision
import harness.HarnessConfig
import harness.Permissions
import harness.runAgent
import llm.scriptedModel
import model.Message
import model.ModelResponse
import model.TextBlock
import model.ToolFn
import model.ToolUseBlock
import tools.calculator

fun ex5() {
    // Инструменты-«актёры» для сценариев:
    val sleepy: ToolFn = { Thread.sleep(60_000); "наконец-то проснулся" } // висит «вечно»
    val chatty: ToolFn = { "строка гигантского лога\n".repeat(5_000) }    // ~110 КБ текста
    val readFile: ToolFn = { "содержимое файла: 42" }                     // «безопасный»
    val deleteDir: ToolFn = { "каталог удалён (понарошку!)" }             // «опасный»

    // G. Инструмент повис (сеть, дедлок, бесконечный цикл). Без таймаута весь агент
    //    застыл бы навсегда. Harness ждёт toolTimeoutMs и превращает зависание в ошибку.
    scenario("G. Повисший инструмент → таймаут")
    runAgent(
        scriptedModel(listOf(
            ModelResponse(listOf(ToolUseBlock("g1", "sleepy", emptyMap())), stopReason = "tool_use"),
            ModelResponse(listOf(TextBlock("Инструмент не ответил вовремя — сообщаю пользователю."))),
        )),
        mutableListOf(Message("user", listOf(TextBlock("Позови повисший инструмент")))),
        toolFns = mapOf("sleepy" to sleepy),
        config = HarnessConfig(toolTimeoutMs = 300),
    )

    // H. Гигантский вывод. «cat» на огромный лог раздул бы историю и съел окно
    //    контекста (и деньги: каждый следующий запрос несёт всю историю). Обрезаем.
    scenario("H. Гигантский вывод инструмента → обрезка")
    runAgent(
        scriptedModel(listOf(
            ModelResponse(listOf(ToolUseBlock("h1", "chatty", emptyMap())), stopReason = "tool_use"),
            ModelResponse(listOf(TextBlock("Вывод пришёл обрезанным, но помеченным — работаю с тем, что есть."))),
        )),
        mutableListOf(Message("user", listOf(TextBlock("Прочитай огромный лог")))),
        toolFns = mapOf("chatty" to chatty),
        config = HarnessConfig(maxToolOutputChars = 120),
    )

    // I. Семантическое зацикливание: модель раз за разом просит ОДИН И ТОТ ЖЕ вызов.
    //    maxIterations поймал бы это поздно и дорого; детектор повторов видит сразу
    //    и возвращает модели подсказку «смени подход» вместо холостого выполнения.
    scenario("I. Один и тот же вызов по кругу → детектор повторов")
    runAgent(
        // сценарий из одного элемента — scriptedModel повторяет его вечно
        scriptedModel(listOf(
            ModelResponse(listOf(ToolUseBlock("i1", "calculator", mapOf("a" to 2, "op" to "+", "b" to 2))), stopReason = "tool_use"),
        )),
        mutableListOf(Message("user", listOf(TextBlock("посчитай 2+2 (и зациклись)")))),
        toolFns = mapOf("calculator" to calculator),
        config = HarnessConfig(maxRepeatedCalls = 2, maxIterations = 5),
    )

    // J. Permissions: не всё, что модель просит, надо выполнять. Политика видит
    //    имя И аргументы вызова и решает: ALLOW (молча), ASK (спросить человека),
    //    DENY (никогда). Отказ — это тоже данные для модели, а не падение.
    scenario("J. Permissions: ALLOW / ASK / DENY")
    val policy = Permissions(
        decide = { call ->
            when (call.name) {
                "read_file" -> Decision.ALLOW  // чтение безопасно — выполняем молча
                "delete_dir" -> Decision.ASK   // необратимое — только с подтверждением
                else -> Decision.DENY          // всё незнакомое запрещено по умолчанию (deny-by-default)
            }
        },
        confirm = { call ->
            // В реальном harness тут диалог с человеком. Для офлайн-демо отвечаем «нет».
            println("    ? подтвердить ${call.name}(${call.input})? [y/n] → n (автоответ демо)")
            false
        },
    )
    runAgent(
        scriptedModel(listOf(
            ModelResponse(listOf(
                ToolUseBlock("j1", "read_file", mapOf("path" to "/etc/motd")),
                ToolUseBlock("j2", "delete_dir", mapOf("path" to "/home/user")),
                ToolUseBlock("j3", "send_email", mapOf("to" to "boss@example.com")),
            ), stopReason = "tool_use"),
            ModelResponse(listOf(TextBlock("Файл прочитал; удаление отклонил пользователь; почта запрещена политикой."))),
        )),
        mutableListOf(Message("user", listOf(TextBlock("Прочитай файл, удали каталог и отправь письмо")))),
        toolFns = mapOf("read_file" to readFile, "delete_dir" to deleteDir, "send_email" to { "письмо отправлено" }),
        config = HarnessConfig(permissions = policy),
    )

    // K. Окно контекста: история выросла, целиком её слать нельзя (лимит окна, деньги).
    //    Harness шлёт модели ВИД: первое сообщение (задача) + заметка о скрытом + хвост.
    //    Канон messages остаётся полным. Смотри строку «5 из 11 сообщений» в выводе.
    scenario("K. История длиннее лимита → скользящее окно")
    val longHistory = mutableListOf(
        Message("user", listOf(TextBlock("Задача: веди учёт моих расходов. (первое сообщение окно сохраняет всегда)"))),
    )
    repeat(5) { i ->
        longHistory.add(Message("assistant", listOf(TextBlock("ответ №${i + 1}"))))
        longHistory.add(Message("user", listOf(TextBlock("вопрос №${i + 2}"))))
    }
    runAgent(
        scriptedModel(listOf(
            ModelResponse(listOf(TextBlock("Отвечаю, видя только окно (задача + последние сообщения), а не всю историю."))),
        )),
        longHistory,
        config = HarnessConfig(maxHistoryMessages = 5),
    )

    // L. Незнакомый stopReason. API развивается: refusal, pause_turn, stop_sequence...
    //    Harness, написанный «под сегодня», не должен падать от значения «из завтра».
    scenario("L. Незнакомый stopReason (например, refusal)")
    runAgent(
        scriptedModel(listOf(
            ModelResponse(listOf(TextBlock("Не могу помочь с этой просьбой.")), stopReason = "refusal"),
        )),
        mutableListOf(Message("user", listOf(TextBlock("Просьба, от которой модель откажется")))),
    )

    // M. Упал сам вызов модели: сеть, 500-ка после всех ретраев адаптера (см. ex4).
    //    Harness не роняет процесс и не теряет историю — она остаётся у вызывающего.
    scenario("M. Вызов модели упал (API недоступен)")
    runAgent(
        { _, _ -> throw RuntimeException("сеть недоступна / API вернул 500 после всех ретраев") },
        mutableListOf(Message("user", listOf(TextBlock("Привет?")))),
    )

    println("\n" + "=".repeat(70))
    println("Итого: предохранителей стало пять — итерации, повторы, таймаут, обрезка,")
    println("окно контекста; плюс permissions. И harness по-прежнему ни разу не упал.")
    println("=".repeat(70))
}
