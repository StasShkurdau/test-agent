/*
 * ClaudeModel.kt — тот же harness, но за моделью НАСТОЯЩИЙ Claude.
 *
 * Главный вывод всего проекта: runAgent() (harness/AgentLoop.kt) НЕ МЕНЯЕТСЯ.
 * Меняется только функция-модель. Мы оборачиваем HTTP-вызов Anthropic API в такой же
 * Model = (messages, tools) -> ModelResponse. Здесь же видно реальный формат
 * "по проводам" (JSON) — наши типы блоков (пакет model) ровно ему и соответствуют.
 *
 * Кроме перевода в JSON адаптер отвечает за СЕТЕВЫЕ краевые случаи — они живут
 * именно тут, а не в цикле runAgent():
 *   - таймауты: на соединение и на весь запрос (иначе агент может повиснуть навечно);
 *   - ретраи с экспоненциальным backoff + jitter для ВРЕМЕННЫХ ошибок:
 *       429 (rate limit), 529 (API перегружен), 5xx (сбой сервера), обрыв сети;
 *     если сервер прислал retry-after — уважаем его;
 *   - остальные 4xx НЕ ретраим: кривой запрос/ключ не починится повтором;
 *   - usage (токены) из ответа отдаём harness'у — он ведёт учёт (observability).
 *
 * Живые сценарии, использующие этот адаптер, — в examples/Ex4RealClaude.kt.
 */
package llm

import java.io.IOException
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration
import kotlin.random.Random
import model.Block
import model.Message
import model.Model
import model.ModelResponse
import model.RawBlock
import model.TextBlock
import model.Tool
import model.ToolResultBlock
import model.ToolUseBlock
import model.Usage
import org.json.JSONArray
import org.json.JSONObject
import org.slf4j.LoggerFactory

// Сетевые ретраи — это тревога, а не обычный ход: уровень warn (см. logback.xml).
private val log = LoggerFactory.getLogger("llm.ClaudeModel")

// --- Наши типы -> JSON (формат Anthropic API) ---
private fun blockToJson(b: Block): JSONObject = when (b) {
    is TextBlock -> JSONObject().put("type", "text").put("text", b.text)
    is ToolUseBlock -> JSONObject().put("type", "tool_use").put("id", b.id)
        .put("name", b.name).put("input", JSONObject(b.input))
    is ToolResultBlock -> JSONObject().put("type", "tool_result")
        .put("tool_use_id", b.toolUseId).put("content", b.content).put("is_error", b.isError)
    is RawBlock -> JSONObject(b.json) // незнакомый блок возвращаем ровно таким, каким получили
}

private fun messageToJson(m: Message): JSONObject =
    JSONObject().put("role", m.role).put("content", JSONArray(m.content.map { blockToJson(it) }))

private fun toolToJson(t: Tool): JSONObject =
    JSONObject().put("name", t.name).put("description", t.description).put("input_schema", JSONObject(t.inputSchema))

// --- JSON ответа (только успешного, HTTP 200) -> наши типы ---
private fun parseResponse(body: String): ModelResponse {
    val json = JSONObject(body)
    val content = json.getJSONArray("content")
    val blocks = (0 until content.length()).map { i ->
        val b = content.getJSONObject(i)
        when (b.getString("type")) {
            "text" -> TextBlock(b.getString("text"))
            "tool_use" -> ToolUseBlock(b.getString("id"), b.getString("name"), b.getJSONObject("input").toMap())
            // Например, thinking у reasoning-моделей (fable): не понимаем — не трогаем,
            // просто проносим через историю как есть (см. RawBlock в model/Block.kt).
            else -> RawBlock(b.toString())
        }
    }
    // usage — сколько токенов съел этот вызов; harness суммирует по всей сессии
    val usage = json.optJSONObject("usage")?.let { Usage(it.optInt("input_tokens"), it.optInt("output_tokens")) }
    return ModelResponse(blocks, json.getString("stop_reason"), usage)
}

/**
 * Шлёт запрос и ретраит ВРЕМЕННЫЕ ошибки: до maxRetries повторов с экспоненциальной
 * паузой (0.5с, 1с, 2с, ...) + случайный jitter, чтобы упавшие клиенты не ломились
 * на сервер синхронной толпой. Постоянные ошибки (4xx) бросаются сразу — их
 * поймает уже runAgent() и мягко остановит сессию, не потеряв историю.
 */
private fun sendWithRetries(http: HttpClient, request: HttpRequest, maxRetries: Int): ModelResponse {
    for (attempt in 0..maxRetries) { // attempt 0 — основной вызов, дальше ретраи
        var retryAfterMs: Long? = null
        val problem = try {
            val response = http.send(request, HttpResponse.BodyHandlers.ofString())
            val code = response.statusCode()
            when {
                code == 200 -> return parseResponse(response.body())
                // 429 — rate limit, 529 — перегрузка, 5xx — сбой сервера: временное, повторяем
                code == 429 || code == 529 || code in 500..599 -> {
                    // если сервер сам сказал, сколько ждать — слушаемся его, а не своей формулы
                    retryAfterMs = response.headers().firstValue("retry-after").orElse(null)?.toLongOrNull()?.times(1000)
                    "HTTP $code: ${response.body().take(120)}"
                }
                // остальные 4xx — невалидный запрос или ключ: повтор не поможет
                else -> throw IllegalStateException("HTTP $code, ретраить бессмысленно: ${response.body().take(300)}")
            }
        } catch (e: IOException) {
            "сеть/таймаут: ${e.message}" // обрыв соединения — тоже временное, ретраим
        }
        if (attempt == maxRetries) throw RuntimeException("исчерпаны $maxRetries ретраев, последняя ошибка: $problem")
        val delay = retryAfterMs ?: (500L * (1L shl attempt) + Random.nextLong(250)) // backoff + jitter
        log.warn("⚠ {} → ретрай {}/{} через {}мс", problem, attempt + 1, maxRetries, delay)
        Thread.sleep(delay)
    }
    error("unreachable")
}

// --- Адаптер: превращает HTTP-вызов Claude в Model нашего формата ---
fun claudeModel(apiKey: String, modelId: String = "claude-opus-4-8", maxTokens: Int = 1024, maxRetries: Int = 4): Model {
    val http = HttpClient.newBuilder()
        .connectTimeout(Duration.ofSeconds(10)) // таймаут на УСТАНОВКУ соединения
        .build()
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
            .timeout(Duration.ofMinutes(2)) // таймаут на ВЕСЬ запрос: висеть вечно нельзя
            .POST(HttpRequest.BodyPublishers.ofString(body.toString()))
            .build()

        sendWithRetries(http, request, maxRetries)
    }
}
