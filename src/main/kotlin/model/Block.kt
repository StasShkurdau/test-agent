/*
 * Блоки контента внутри сообщений — 1-в-1 формат Anthropic Messages API.
 * Благодаря этому один и тот же runAgent() работает и с игрушечной моделью
 * (llm/FakeModels.kt), и с настоящим Claude (llm/ClaudeModel.kt).
 */
package model

/** Блок контента внутри сообщения или ответа. */
sealed interface Block

/** Обычный текст. */
data class TextBlock(val text: String) : Block

/** Просьба модели вызвать инструмент. Модель ГЕНЕРИРУЕТ такой блок, но не выполняет его. */
data class ToolUseBlock(val id: String, val name: String, val input: Map<String, Any?>) : Block

/** Результат выполнения инструмента. Его создаёт harness и возвращает модели. */
data class ToolResultBlock(val toolUseId: String, val content: String, val isError: Boolean = false) : Block

/**
 * Блок, который harness НЕ понимает (например, thinking у reasoning-моделей):
 * храним сырой JSON и при следующем запросе возвращаем в API как есть.
 * Тот же принцип forward compatibility, что и с незнакомым stopReason (кейс L),
 * только строже: незнакомый блок нельзя ни выбросить, ни превратить в текст —
 * например, thinking-блоки подписаны, и API отвергнет историю, где их подменили.
 */
data class RawBlock(val json: String) : Block
