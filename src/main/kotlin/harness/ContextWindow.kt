package harness

import model.Message
import model.TextBlock

/**
 * Возвращает «окно» истории для отправки модели: если сообщений больше лимита,
 * старая середина выбрасывается (sliding window). Канон messages не трогаем —
 * режем только вид. Правила, без которых реальный API отвергнет запрос:
 *
 *  - ПЕРВОЕ сообщение (постановку задачи) сохраняем всегда — иначе агент забудет,
 *    что вообще делает; к нему дописываем заметку о скрытом куске;
 *  - окно после первого сообщения должно начинаться с assistant-сообщения: тогда
 *    роли продолжают чередоваться И пара tool_use → tool_result не разрывается
 *    (tool_result живёт в user-сообщении, а его tool_use — в assistant прямо перед ним;
 *    tool_result без своего tool_use API не примет).
 *
 * Следующая ступень (здесь не делаем) — не выбрасывать середину, а СУММИРОВАТЬ её
 * моделью в короткую сводку (compaction) — так критичная информация не теряется.
 */
fun contextView(messages: List<Message>, maxMessages: Int): List<Message> {
    val limit = maxMessages.coerceAtLeast(4) // меньше не имеет смысла: первое сообщение + хоть какой-то хвост
    if (messages.size <= limit) return messages

    var start = messages.size - (limit - 1) // -1: одно место занято первым сообщением
    while (start < messages.size && messages[start].role != "assistant") start++

    val first = messages.first()
    val note = TextBlock("[… harness скрыл ${start - 1} старых сообщений, чтобы уложиться в окно контекста …]")
    return listOf(Message(first.role, first.content + note)) + messages.subList(start, messages.size)
}
