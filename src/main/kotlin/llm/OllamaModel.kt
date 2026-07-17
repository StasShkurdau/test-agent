/*
 * OllamaModel.kt — тот же harness, но за моделью ЛОКАЛЬНАЯ открытая модель через Ollama.
 *
 * Ollama (ollama.com) гоняет открытые модели (qwen, llama, mistral...) на твоём
 * железе и поднимает HTTP-сервер на localhost:11434. Ни ключа, ни денег, ни интернета.
 *
 * Зачем отдельный адаптер, если есть ClaudeModel.kt? У Ollama ДРУГОЙ ДИАЛЕКТ API
 * (стиль OpenAI, а не Anthropic):
 *   - контент сообщения — просто строка, а не список блоков;
 *   - вызовы инструментов — отдельное поле tool_calls, причём БЕЗ id
 *     (id придумывает адаптер — harness'у они нужны, чтобы связать вызов с результатом);
 *   - результат инструмента — отдельная роль "tool", по одному сообщению НА КАЖДЫЙ
 *     результат (а не все результаты списком в одном user-сообщении, как у Anthropic);
 *     флага is_error нет — ошибка едет просто текстом;
 *   - причина остановки — done_reason ("stop"/"length"), а не stop_reason;
 *   - токены — prompt_eval_count / eval_count, а не usage.input_tokens/output_tokens.
 * Адаптер сглаживает все различия — и runAgent() снова не меняется ни на строчку.
 *
 * И контраст с ClaudeModel.kt: здесь НЕТ ретраев с backoff и jitter. localhost
 * не рвётся, не шлёт 429 и не перегружается толпой клиентов — сетевые краевые
 * случаи оказываются свойством УДАЛЁННОГО API, а не harness'а как такового.
 */
package llm

import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration
import model.Block
import model.Message
import model.Model
import model.ModelResponse
import model.TextBlock
import model.Tool
import model.ToolResultBlock
import model.ToolUseBlock
import model.Usage
import org.json.JSONArray
import org.json.JSONObject

const val OLLAMA_URL = "http://localhost:11434"

/** Список скачанных моделей — или null, если сервер не отвечает (не запущен). */
fun ollamaModels(baseUrl: String = OLLAMA_URL): List<String>? = try {
    val http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build()
    val request = HttpRequest.newBuilder(URI.create("$baseUrl/api/tags"))
        .timeout(Duration.ofSeconds(3)).GET().build()
    val response = http.send(request, HttpResponse.BodyHandlers.ofString())
    if (response.statusCode() != 200) null
    else JSONObject(response.body()).getJSONArray("models").let { arr ->
        (0 until arr.length()).map { arr.getJSONObject(it).getString("name") }
    }
} catch (e: Exception) {
    null
}

// --- Наши типы -> JSON (диалект Ollama) ---

private fun toolToJson(t: Tool): JSONObject = JSONObject().put("type", "function").put(
    "function",
    JSONObject().put("name", t.name).put("description", t.description)
        .put("parameters", JSONObject(t.inputSchema)), // та же JSON-схема, другое имя поля
)

private fun messagesToJson(messages: List<Message>): JSONArray {
    val toolNames = mutableMapOf<String, String>() // id вызова -> имя инструмента (Ollama хочет имя, не id)
    val out = JSONArray()
    for (m in messages) {
        val text = m.content.filterIsInstance<TextBlock>().joinToString("\n") { it.text }
        val calls = m.content.filterIsInstance<ToolUseBlock>()
        val results = m.content.filterIsInstance<ToolResultBlock>()
        calls.forEach { toolNames[it.id] = it.name }
        when {
            // Диалект: каждый результат инструмента — ОТДЕЛЬНОЕ сообщение роли "tool".
            // Инвариант «все результаты одним user-сообщением» — правило Anthropic API;
            // адаптер честно переводит его в правило Ollama. Harness об этом не знает.
            results.isNotEmpty() -> results.forEach { r ->
                out.put(
                    JSONObject().put("role", "tool")
                        .put("tool_name", toolNames[r.toolUseId] ?: "unknown")
                        .put("content", r.content),
                )
            }
            calls.isNotEmpty() -> out.put(
                JSONObject().put("role", m.role).put("content", text).put(
                    "tool_calls",
                    JSONArray(calls.map { c ->
                        JSONObject().put(
                            "function",
                            JSONObject().put("name", c.name).put("arguments", JSONObject(c.input)),
                        )
                    }),
                ),
            )
            else -> out.put(JSONObject().put("role", m.role).put("content", text))
        }
    }
    return out
}

// --- JSON ответа -> наши типы ---

private fun parseOllamaResponse(body: String, nextId: () -> String): ModelResponse {
    val json = JSONObject(body)
    val msg = json.getJSONObject("message")
    val blocks = mutableListOf<Block>()
    msg.optString("content").takeIf { it.isNotBlank() }?.let { blocks.add(TextBlock(it)) }
    val calls = msg.optJSONArray("tool_calls")
    if (calls != null) {
        for (i in 0 until calls.length()) {
            val fn = calls.getJSONObject(i).getJSONObject("function")
            // У Ollama вызовы без id — придумываем сами: runAgent() свяжет по нему
            // tool_use с tool_result, а обратно в Ollama id не поедет (см. messagesToJson).
            blocks.add(ToolUseBlock(nextId(), fn.getString("name"), fn.optJSONObject("arguments")?.toMap() ?: emptyMap()))
        }
    }
    val stopReason = when {
        // Отдельной причины "tool_use" у Ollama нет — выводим её из наличия tool_calls.
        calls != null && calls.length() > 0 -> "tool_use"
        json.optString("done_reason") == "length" -> "max_tokens" // переводим в словарь Anthropic
        json.optString("done_reason") == "stop" -> "end_turn"
        else -> json.optString("done_reason", "end_turn")
    }
    val usage = Usage(json.optInt("prompt_eval_count"), json.optInt("eval_count"))
    return ModelResponse(blocks, stopReason, usage)
}

// --- Адаптер: превращает HTTP-вызов Ollama в Model нашего формата ---
fun ollamaModel(
    modelId: String = "qwen2.5:7b",
    maxTokens: Int = 1024,
    baseUrl: String = OLLAMA_URL,
): Model {
    val http = HttpClient.newBuilder()
        .connectTimeout(Duration.ofSeconds(5))
        .build()
    var callCounter = 0
    return { messages, tools ->
        val body = JSONObject()
            .put("model", modelId)
            .put("stream", false) // ответ целиком; стриминг — сознательное упрощение (см. README)
            .put("options", JSONObject().put("num_predict", maxTokens)) // аналог max_tokens
            .put("messages", messagesToJson(messages))
            .put("tools", JSONArray(tools.map { toolToJson(it) }))

        val request = HttpRequest.newBuilder(URI.create("$baseUrl/api/chat"))
            .header("content-type", "application/json")
            // Первый запрос грузит модель с диска в память (десятки секунд), а генерация
            // на CPU небыстрая — таймаут щедрый. Но он ЕСТЬ: висеть вечно нельзя.
            .timeout(Duration.ofMinutes(10))
            .POST(HttpRequest.BodyPublishers.ofString(body.toString()))
            .build()

        // Ошибки не ретраим: у localhost они не «временные» (сервер лежит или модели нет).
        // Исключение уйдёт в runAgent() — он мягко остановится, не потеряв историю (кейс M).
        val response = http.send(request, HttpResponse.BodyHandlers.ofString())
        check(response.statusCode() == 200) {
            "Ollama ответил HTTP ${response.statusCode()}: ${response.body().take(300)}"
        }
        parseOllamaResponse(response.body()) { "call_${++callCounter}" }
    }
}
