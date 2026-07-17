/*
 * LiveScenarios.kt — живые сценарии, общие для ex4 (Claude по API) и ex6
 * (локальная модель через Ollama). Краевые случаи, которые в ex3/ex5 отыгрывала
 * скриптованная модель, здесь отыгрывает настоящая.
 *
 * Сценарию всё равно, КТО за моделью: он получает фабрику newModel(maxTokens)
 * и крутит тот же runAgent(). Это главный вывод проекта, доведённый до конца:
 * от смены модели (Claude ↔ локальный Qwen) не меняется ни цикл, ни даже
 * сценарии поверх него — меняется только адаптер в пакете llm.
 */
package examples

import harness.Decision
import harness.HarnessConfig
import harness.Permissions
import harness.runAgent
import model.Message
import model.Model
import model.TextBlock
import model.Tool
import model.ToolFn
import tools.CALCULATOR_TOOL
import tools.calculator

/** Фабрика моделей: сценарий говорит, сколько токенов ему нужно, — адаптер решает, как. */
internal typealias ModelFactory = (maxTokens: Int) -> Model

internal val LIVE_SCENARIOS: List<Pair<String, (ModelFactory) -> Unit>> = listOf(
    "базовый tool use — как ex2, но модель настоящая" to ::liveToolUse,
    "параллельные вызовы инструментов (кейс D вживую)" to ::liveParallelCalls,
    "инструмент упал — модель выкручивается сама (кейс B вживую)" to ::liveToolError,
    "permissions: ASK — подтверждение человеком в консоли (кейс J вживую)" to ::livePermissions,
    "max_tokens — настоящая модель упирается в лимит (кейс F вживую)" to ::liveMaxTokens,
)

/** Прогоняет один сценарий (номер) или все (null) на модели из фабрики. */
internal fun runLiveScenarios(newModel: ModelFactory, scenario: Int?) {
    val toRun = scenario?.let { listOf(it) } ?: (1..LIVE_SCENARIOS.size).toList()
    for (n in toRun) {
        val (title, run) = LIVE_SCENARIOS[n - 1]
        println("\n═══ Сценарий $n/${LIVE_SCENARIOS.size}: $title ═══")
        run(newModel)
    }
}

// --- Сценарий 1: базовый tool use (живая версия ex2) ---
private fun liveToolUse(newModel: ModelFactory) {
    val messages = mutableListOf(
        Message("user", listOf(TextBlock("Сколько будет 23 * 19? Посчитай калькулятором.")))
    )
    runAgent(newModel(1024), messages, listOf(CALCULATOR_TOOL), mapOf("calculator" to calculator))
    println("  → тот же круг, что в ex2: модель просит, harness выполняет, модель отвечает.")
}

// --- Сценарий 2: несколько tool_use в одном ответе (кейс D вживую) ---
private fun liveParallelCalls(newModel: ModelFactory) {
    val messages = mutableListOf(
        Message("user", listOf(TextBlock(
            "Посчитай калькулятором два выражения: 17 * 23 и 391 / 17. " +
                "Сделай оба вызова инструмента сразу, в одном ответе.",
        )))
    )
    runAgent(newModel(1024), messages, listOf(CALCULATOR_TOOL), mapOf("calculator" to calculator))
    println("  → если модель прислала два tool_use в одном ответе — это кейс D вживую:")
    println("    оба результата ушли ОДНИМ user-сообщением. (Звать по одному — тоже её право.)")
}

// --- Сценарий 3: инструмент бросает исключение (кейс B вживую) ---
private fun liveToolError(newModel: ModelFactory) {
    val messages = mutableListOf(
        Message("user", listOf(TextBlock("Посчитай калькулятором, сколько будет 100 / 0.")))
    )
    runAgent(newModel(1024), messages, listOf(CALCULATOR_TOOL), mapOf("calculator" to calculator))
    println("  → кейс B вживую: деление на ноль стало is_error-результатом, агент не упал,")
    println("    а настоящая модель сама объяснила пользователю, в чём проблема.")
}

// --- Сценарий 4: permissions с НАСТОЯЩИМ человеком в петле (кейс J вживую) ---
private val READ_FILE_TOOL = Tool(
    name = "read_file",
    description = "Читает текстовый файл и возвращает его содержимое.",
    inputSchema = mapOf(
        "type" to "object",
        "properties" to mapOf("path" to mapOf("type" to "string", "description" to "путь к файлу")),
        "required" to listOf("path"),
    ),
)

private val DELETE_FILE_TOOL = Tool(
    name = "delete_file",
    description = "Удаляет файл. Необратимо.",
    inputSchema = mapOf(
        "type" to "object",
        "properties" to mapOf("path" to mapOf("type" to "string", "description" to "путь к файлу")),
        "required" to listOf("path"),
    ),
)

private fun livePermissions(newModel: ModelFactory) {
    println("  (сейчас модель попросит delete_file — решение за тобой: ответь y или n)")
    // Инструменты фейковые: диск не трогаем, важна механика прав, а не файлы.
    val toolFns = mapOf<String, ToolFn>(
        "read_file" to { args -> "содержимое ${args["path"]}: «черновик; файл временный, после прочтения можно удалить»" },
        "delete_file" to { args -> "файл ${args["path"]} удалён (понарошку — инструмент фейковый)" },
    )
    val permissions = Permissions(
        decide = { call ->
            when (call.name) {
                "read_file" -> Decision.ALLOW  // чтение безопасно — молча
                "delete_file" -> Decision.ASK  // удаление — только с согласия человека
                else -> Decision.DENY          // незнакомое — deny-by-default
            }
        },
        confirm = { call ->
            print("  ?? модель просит ${call.name}(${call.input}) — разрешить? [y/N]: ")
            System.out.flush()
            val answer = readLine()?.trim()?.lowercase()
            if (answer == null) println("(stdin недоступен — считаю отказом)")
            answer in setOf("y", "yes", "д", "да")
        },
    )
    val messages = mutableListOf(
        Message("user", listOf(TextBlock(
            "Прочитай файл notes.txt. Если он помечен как временный — удали его и скажи, что сделал.",
        )))
    )
    runAgent(
        newModel(1024),
        messages,
        listOf(READ_FILE_TOOL, DELETE_FILE_TOOL),
        toolFns,
        HarnessConfig(permissions = permissions),
    )
    println("  → кейс J вживую: read_file прошёл молча (ALLOW), delete_file решал человек (ASK);")
    println("    отказ — не исключение, а данные, на которые модель отвечает по-человечески.")
}

// --- Сценарий 5: ответ упирается в max_tokens (кейс F вживую) ---
private fun liveMaxTokens(newModel: ModelFactory) {
    // Лимит специально крошечный, чтобы настоящая модель гарантированно упёрлась в него.
    val messages = mutableListOf(
        Message("user", listOf(TextBlock(
            "Объясни подробно, что такое harness вокруг LLM и какие краевые случаи он должен обрабатывать.",
        )))
    )
    runAgent(newModel(80), messages)
    println("  → кейс F вживую: stop_reason=\"max_tokens\" — harness заметил обрезанный ответ,")
    println("    а не выдал обрезок за готовый. (У reasoning-моделей в лимит входит и thinking —")
    println("    видимый текст может даже не начаться, но причина остановки та же.)")
}
