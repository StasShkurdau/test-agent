package model

/** Сколько токенов съел один вызов модели. Реальный API присылает это в поле usage. */
data class Usage(val inputTokens: Int, val outputTokens: Int)

/** Ответ модели: блоки + причина остановки (end_turn | tool_use | max_tokens | ...) + токены. */
data class ModelResponse(val content: List<Block>, val stopReason: String = "end_turn", val usage: Usage? = null)
