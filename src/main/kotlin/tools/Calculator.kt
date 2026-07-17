/*
 * Calculator.kt — инструмент-калькулятор для примеров: реализация + схема.
 */
package tools

import model.Tool
import model.ToolFn

// ---------------------------------------------------------------------------
// Реализация: обычная функция (аргументы) -> строка.
// Harness вызовет её как calculator(toolUse.input). Функция сама достаёт нужные
// ключи из map и БРОСАЕТ исключение, если чего-то не хватает — это демонстрирует
// краевые случаи "кривые аргументы" и "инструмент упал".
// ---------------------------------------------------------------------------
val calculator: ToolFn = { args ->
    val a = (args["a"] ?: throw IllegalArgumentException("не хватает аргумента 'a'")) as Int
    val op = (args["op"] ?: throw IllegalArgumentException("не хватает аргумента 'op'")) as String
    val b = (args["b"] ?: throw IllegalArgumentException("не хватает аргумента 'b'")) as Int
    val result: Any = when (op) {
        "+" -> a + b
        "-" -> a - b
        "*" -> a * b
        "/" -> if (b == 0) throw ArithmeticException("деление на ноль") else a.toDouble() / b
        else -> throw IllegalArgumentException("неизвестная операция: $op")
    }
    result.toString()
}

/** Описание калькулятора для модели (JSON-схема, формат Anthropic API). */
val CALCULATOR_TOOL = Tool(
    name = "calculator",
    description = "Вычисляет a op b, где op — один из + - * /.",
    inputSchema = mapOf(
        "type" to "object",
        "properties" to mapOf(
            "a" to mapOf("type" to "integer", "description" to "первое число"),
            "op" to mapOf("type" to "string", "enum" to listOf("+", "-", "*", "/"), "description" to "операция"),
            "b" to mapOf("type" to "integer", "description" to "второе число"),
        ),
        "required" to listOf("a", "op", "b"),
    ),
)
