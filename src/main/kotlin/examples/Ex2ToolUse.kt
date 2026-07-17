/*
 * Ex2ToolUse.kt — инструменты (tool use), сердце любого агента.
 * Офлайн (без ключа к API). Запуск: ./run.sh ex2
 *
 * Модель НЕ умеет считать сама. Она умеет только СКАЗАТЬ "вызови calculator".
 * Реально выполняет инструмент — harness. Полный круг:
 *   1. Пользователь: "Сколько будет 23 * 19?"
 *   2. Модель  → tool_use: calculator(a=23, op='*', b=19)
 *   3. Harness → РЕАЛЬНО считает calculator(...) = 437
 *   4. Harness → возвращает модели ToolResultBlock "437"
 *   5. Модель  → end_turn, текст "Результат: 437"
 *
 * Цикл runAgent() тот же, что в ex1. Добавились tools (что модель ВИДИТ)
 * и toolFns (чем harness ВЫПОЛНЯЕТ).
 */
package examples

import harness.runAgent
import llm.ruleModel
import model.Message
import model.TextBlock
import tools.CALCULATOR_TOOL
import tools.calculator

fun ex2() {
    val model = ruleModel()
    val tools = listOf(CALCULATOR_TOOL)              // описания-схемы: их видит модель
    val toolFns = mapOf("calculator" to calculator)  // реализации: их выполняет harness

    val messages = mutableListOf(Message("user", listOf(TextBlock("Сколько будет 23 * 19?"))))
    runAgent(model, messages, tools, toolFns)

    println("\n=== Внутренняя история (заметь блоки ToolUseBlock и ToolResultBlock) ===")
    for (m in messages) println("  [${m.role}] ${m.content}")
}
