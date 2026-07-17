/*
 * Permissions: что агенту можно молча, что — только спросив, что — никогда.
 */
package harness

import model.ToolUseBlock

/** Решение политики по одному конкретному вызову инструмента. */
enum class Decision {
    ALLOW, // безопасно (прочитать файл) — выполняем молча
    ASK,   // рискованно (удалить каталог, отправить письмо) — только с подтверждением
    DENY,  // запрещено всегда — даже не спрашиваем
}

/**
 * Модель прав. decide смотрит на вызов (имя + аргументы!) и выносит решение;
 * confirm — это «спросить человека» (в проде — кнопка в UI, здесь — консоль/заглушка).
 * Важно: политика видит и АРГУМЕНТЫ — «bash(ls)» и «bash(rm -rf /)» — разные решения.
 */
data class Permissions(
    val decide: (ToolUseBlock) -> Decision = { Decision.ALLOW },
    val confirm: (ToolUseBlock) -> Boolean = { true },
)
