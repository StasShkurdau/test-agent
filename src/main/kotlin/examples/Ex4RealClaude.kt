/*
 * Ex4RealClaude.kt — живые сценарии (examples/LiveScenarios.kt) на настоящем
 * Claude по API. Сам адаптер (HTTP + JSON, таймауты, ретраи) — в llm/ClaudeModel.kt;
 * здесь только выбор модели аргументом и поиск ключа.
 *
 * Нужен ключ (без него пример вежливо пропустится). Ищется в двух местах:
 *   1) local.properties в корне проекта:  anthropic.api.key=sk-ant-...
 *      (файл в .gitignore — ключ НИКОГДА не коммитим и не пишем в код);
 *   2) переменная окружения ANTHROPIC_API_KEY.
 * Запуск: ./run.sh ex4 [opus|sonnet|haiku|fable|claude-<полный-id>] [1..5|all]
 *   ./run.sh ex4            — все сценарии на opus (claude-opus-4-8)
 *   ./run.sh ex4 haiku 3    — только сценарий 3 на haiku
 *
 * Совсем без ключа те же сценарии можно прогнать на локальной модели: ./run.sh ex6
 */
package examples

import java.io.File
import java.util.Properties
import llm.claudeModel

/**
 * Ключ НИКОГДА не пишем в код. Ищем его в двух местах, по порядку:
 *   1) local.properties в корне проекта (строка anthropic.api.key=sk-ant-...) —
 *      файл в .gitignore, поэтому в git не утечёт;
 *   2) переменная окружения ANTHROPIC_API_KEY — удобно для CI и разовых запусков.
 */
private fun findApiKey(): String? {
    val file = File("local.properties")
    if (file.exists()) {
        val props = Properties()
        file.inputStream().use { props.load(it) }
        props.getProperty("anthropic.api.key")?.takeIf { it.isNotBlank() }?.let { return it.trim() }
    }
    return System.getenv("ANTHROPIC_API_KEY")?.takeIf { it.isNotBlank() }
}

private val CLAUDE_MODELS = linkedMapOf(
    "opus" to "claude-opus-4-8",   // по умолчанию: флагман линейки Opus
    "sonnet" to "claude-sonnet-5", // баланс цены и качества
    "haiku" to "claude-haiku-4-5", // самый быстрый и дешёвый
    "fable" to "claude-fable-5",   // топ-модель; thinking всегда включён (и дороже)
)

fun ex4(args: List<String> = emptyList()) {
    // Разбор аргументов: каждый — либо модель (алиас или полный id), либо номер сценария.
    var modelId = CLAUDE_MODELS.getValue("opus")
    var scenario: Int? = null // null = прогнать все
    for (arg in args) {
        when {
            arg in CLAUDE_MODELS -> modelId = CLAUDE_MODELS.getValue(arg)
            arg.startsWith("claude-") -> modelId = arg // полный id — для модели вне списка алиасов
            arg == "all" -> scenario = null
            arg.toIntOrNull()?.let { it in 1..LIVE_SCENARIOS.size } == true -> scenario = arg.toInt()
            else -> {
                println("Не понял аргумент «$arg».")
                println("Использование: ./run.sh ex4 [${CLAUDE_MODELS.keys.joinToString("|")}|claude-<полный-id>] [1..${LIVE_SCENARIOS.size}|all]")
                return
            }
        }
    }

    val apiKey = findApiKey()
    if (apiKey == null) {
        println("Ключ не найден — пропускаю вызовы Claude.")
        println("Вставь его в local.properties (строка anthropic.api.key=sk-ant-...)")
        println("или экспортируй переменную окружения ANTHROPIC_API_KEY.")
        println("Без ключа ТЕ ЖЕ сценарии идут на локальной модели:  ./run.sh ex6")
        return
    }

    println("Модель: $modelId")
    println("Алиасы: ${CLAUDE_MODELS.entries.joinToString(", ") { "${it.key} → ${it.value}" }}")
    println("Один сценарий на другой модели:  ./run.sh ex4 haiku 3")

    runLiveScenarios({ maxTokens -> claudeModel(apiKey, modelId, maxTokens) }, scenario)

    println("\nЗаметь: во всех сценариях крутится тот же runAgent(), что и в ex2/ex3/ex5, —")
    println("сменилась только функция-модель. Строки «usage: ...» — реальные токены:")
    println("прогони один сценарий на haiku и opus и сравни цену и поведение.")
}
