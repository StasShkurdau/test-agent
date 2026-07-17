/*
 * Ex6LocalOllama.kt — те же живые сценарии, что в ex4, но модель ЛОКАЛЬНАЯ:
 * бесплатно, без ключа и без интернета. Нужен запущенный Ollama (ollama.com).
 *
 * Подготовка (один раз):
 *   ollama serve &            # поднять сервер (если не запущен как служба)
 *   ollama pull qwen2.5:7b    # скачать модель (~4.7 ГБ)
 *
 * Запуск: ./run.sh ex6 [qwen|llama|<имя-модели-ollama>] [1..5|all]
 *   ./run.sh ex6            — все сценарии на qwen2.5:7b
 *   ./run.sh ex6 llama 3    — только сценарий 3 на llama3.2:3b
 */
package examples

import llm.OLLAMA_URL
import llm.ollamaModel
import llm.ollamaModels

private val OLLAMA_ALIASES = linkedMapOf(
    "qwen" to "qwen2.5:7b",   // по умолчанию: уверенно работает с инструментами (~4.7 ГБ)
    "llama" to "llama3.2:3b", // заметно легче и быстрее (~2 ГБ), но ошибается чаще
)

fun ex6(args: List<String> = emptyList()) {
    var modelId = OLLAMA_ALIASES.getValue("qwen")
    var scenario: Int? = null // null = прогнать все
    for (arg in args) {
        when {
            arg in OLLAMA_ALIASES -> modelId = OLLAMA_ALIASES.getValue(arg)
            arg == "all" -> scenario = null
            arg.toIntOrNull()?.let { it in 1..LIVE_SCENARIOS.size } == true -> scenario = arg.toInt()
            else -> modelId = arg // любое другое слово — имя модели Ollama (например, qwen3:8b)
        }
    }

    val installed = ollamaModels()
    if (installed == null) {
        println("Ollama-сервер не отвечает ($OLLAMA_URL) — пропускаю живые сценарии.")
        println("Поднять его:  ollama serve    (установка: https://ollama.com/download)")
        println("Механику можно посмотреть офлайн:  ./run.sh ex2  и  ./run.sh ex5")
        return
    }
    if (installed.none { it == modelId || it.substringBefore(":") == modelId }) {
        println("Модель «$modelId» ещё не скачана. Есть локально: " +
            if (installed.isEmpty()) "ничего" else installed.joinToString(", "))
        println("Скачать:  ollama pull $modelId")
        return
    }

    println("Модель: $modelId — локальная, крутится на этом компьютере, ключ не нужен")
    println("Алиасы: ${OLLAMA_ALIASES.entries.joinToString(", ") { "${it.key} → ${it.value}" }};")
    println("        подойдёт и любая другая модель из `ollama list`:  ./run.sh ex6 qwen3:8b")
    println("Один сценарий:  ./run.sh ex6 llama 3")

    runLiveScenarios({ maxTokens -> ollamaModel(modelId, maxTokens) }, scenario)

    println("\nЗаметь: сценарии — буквально те же функции, что в ex4 (examples/LiveScenarios.kt),")
    println("и runAgent() всё тот же. Сменился только адаптер: llm/OllamaModel.kt вместо")
    println("llm/ClaudeModel.kt — другой диалект API целиком спрятан в переводе JSON.")
}
