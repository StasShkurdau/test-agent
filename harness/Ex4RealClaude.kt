/*
 * Ex4RealClaude.kt — тот же harness, но за моделью НАСТОЯЩИЙ Claude.
 *
 * Главный вывод всего проекта: runAgent() (из Harness.kt) НЕ МЕНЯЕТСЯ. Меняется
 * только функция-модель. Мы оборачиваем HTTP-вызов Anthropic API в такой же
 * Model = (messages, tools) -> ModelResponse. Здесь же видно реальный формат
 * "по проводам" (JSON) — наши типы блоков ровно ему и соответствуют.
 *
 * Компилируется ВМЕСТЕ с Harness.kt и FakeModel.kt (переиспользуем runAgent,
 * calculator, CALCULATOR_TOOL — никакого дублирования). Зависимости: HTTP-клиент
 * из JDK (java.net.http) + крошечная org.json (лежит в lib/, ./run.sh скачает).
 *
 * Нужно:  export ANTHROPIC_API_KEY=sk-ant-...   (без ключа скрипт вежливо пропустится)
 * Запуск: ./run.sh ex4
 */
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import org.json.JSONArray
import org.json.JSONObject

// --- Наши типы -> JSON (формат Anthropic API) ---
private fun blockToJson(b: Block): JSONObject = when (b) {
    is TextBlock -> JSONObject().put("type", "text").put("text", b.text)
    is ToolUseBlock -> JSONObject().put("type", "tool_use").put("id", b.id)
        .put("name", b.name).put("input", JSONObject(b.input))
    is ToolResultBlock -> JSONObject().put("type", "tool_result")
        .put("tool_use_id", b.toolUseId).put("content", b.content).put("is_error", b.isError)
}

private fun messageToJson(m: Message): JSONObject =
    JSONObject().put("role", m.role).put("content", JSONArray(m.content.map { blockToJson(it) }))

private fun toolToJson(t: Tool): JSONObject =
    JSONObject().put("name", t.name).put("description", t.description).put("input_schema", JSONObject(t.inputSchema))

// --- Адаптер: превращает HTTP-вызов Claude в Model нашего формата ---
fun claudeModel(apiKey: String, modelId: String = "claude-opus-4-8", maxTokens: Int = 1024): Model {
    val http = HttpClient.newHttpClient()
    return { messages, tools ->
        val body = JSONObject()
            .put("model", modelId)
            .put("max_tokens", maxTokens)
            .put("tools", JSONArray(tools.map { toolToJson(it) }))
            .put("messages", JSONArray(messages.map { messageToJson(it) }))

        val request = HttpRequest.newBuilder(URI.create("https://api.anthropic.com/v1/messages"))
            .header("x-api-key", apiKey)
            .header("anthropic-version", "2023-06-01")
            .header("content-type", "application/json")
            .POST(HttpRequest.BodyPublishers.ofString(body.toString()))
            .build()

        val response = http.send(request, HttpResponse.BodyHandlers.ofString())
        val json = JSONObject(response.body())

        // --- JSON ответа -> наши типы ---
        val content = json.getJSONArray("content")
        val blocks = (0 until content.length()).map { i ->
            val b = content.getJSONObject(i)
            when (b.getString("type")) {
                "text" -> TextBlock(b.getString("text"))
                "tool_use" -> ToolUseBlock(b.getString("id"), b.getString("name"), b.getJSONObject("input").toMap())
                else -> TextBlock("[блок типа ${b.getString("type")}]")
            }
        }
        ModelResponse(blocks, json.getString("stop_reason"))
    }
}

fun main() {
    val apiKey = System.getenv("ANTHROPIC_API_KEY")
    if (apiKey.isNullOrBlank()) {
        println("Нет ANTHROPIC_API_KEY в окружении — пропускаю реальный вызов.")
        println("Механику можно посмотреть офлайн:  ./run.sh ex2")
        return
    }

    val model = claudeModel(apiKey)
    val tools = listOf(CALCULATOR_TOOL)
    val toolFns = mapOf("calculator" to calculator)

    val messages = mutableListOf(
        Message("user", listOf(TextBlock("Сколько будет 23 * 19? Используй калькулятор.")))
    )
    runAgent(model, messages, tools, toolFns)

    println("\nЗаметь: цикл — тот же runAgent(), что и в ex2. Сменилась только модель.")
}
