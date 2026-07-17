/*
 * Ex1Memory.kt — самый голый harness: цикл + хранение истории. Инструментов ещё нет.
 * Офлайн (без ключа к API). Запуск: ./run.sh ex1
 *
 * Что важно увидеть:
 *   • Модель СТАТЕЛЕСНА — ничего не помнит между вызовами.
 *   • Память диалога живёт в harness, в списке messages.
 *   • Каждый ход harness присылает модели ВСЮ историю заново.
 */
package examples

import harness.runAgent
import llm.scriptedModel
import model.Message
import model.ModelResponse
import model.TextBlock

fun ex1() {
    // "Модель" просто отдаёт два заготовленных ответа по очереди.
    // Оба со stopReason="end_turn" (по умолчанию) → цикл делает ровно одну итерацию.
    val model = scriptedModel(listOf(
        ModelResponse(listOf(TextBlock("Привет! Я модель, живущая внутри harness."))),
        ModelResponse(listOf(TextBlock("Ты спрашивал, кто я. Я это 'помню' только потому, " +
            "что harness прислал мне всю историю целиком."))),
    ))

    println("=== Ход 1 ===")
    val messages = mutableListOf(Message("user", listOf(TextBlock("Привет, кто ты?"))))
    runAgent(model, messages)

    println("\n=== Ход 2 (тот же диалог) ===")
    // Чтобы продолжить, harness просто ДОПИСЫВАЕТ сообщение пользователя и снова
    // крутит цикл. Модель получит и старые сообщения тоже.
    messages.add(Message("user", listOf(TextBlock("Что ты обо мне помнишь?"))))
    runAgent(model, messages)

    println("\n=== Вся история, которую хранит harness ===")
    for (m in messages) {
        val text = m.content.filterIsInstance<TextBlock>().joinToString(" ") { it.text }
        println("  [${m.role}] $text")
    }
}
