package harness

import java.util.concurrent.Callable
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import model.ToolFn
import model.ToolResultBlock
import model.ToolUseBlock
import org.slf4j.LoggerFactory

// Уровень задаётся в logback.xml: info — обычный ход (запрос/результат инструмента),
// warn — отказы прав, неизвестный инструмент, падение вызова.
private val log = LoggerFactory.getLogger("harness.ToolDispatch")

/** Пул для запуска инструментов: даёт возможность прервать повисший вызов по таймауту. */
private val toolExecutor = Executors.newCachedThreadPool { r ->
    Thread(r, "tool-runner").apply { isDaemon = true }
}

/**
 * Выполняет ОДИН запрос инструмента и возвращает блок ToolResultBlock.
 * Ключевой принцип: что бы ни случилось, harness НЕ падает, а возвращает модели
 * осмысленный результат (в т.ч. текст ошибки). Модель тогда исправляется сама.
 */
fun dispatch(toolUse: ToolUseBlock, toolFns: Map<String, ToolFn>, config: HarnessConfig): ToolResultBlock {
    log.info("→ модель просит инструмент: {}({})", toolUse.name, toolUse.input)

    // Краевой случай J: ПРАВА проверяем раньше всего остального.
    when (config.permissions.decide(toolUse)) {
        Decision.DENY -> {
            val msg = "Ошибка: вызов '${toolUse.name}' запрещён политикой безопасности."
            log.warn("⛔ {}", msg)
            return ToolResultBlock(toolUse.id, msg, isError = true)
        }
        Decision.ASK -> if (!config.permissions.confirm(toolUse)) {
            val msg = "Пользователь отклонил вызов '${toolUse.name}'."
            log.warn("⛔ {}", msg)
            return ToolResultBlock(toolUse.id, msg, isError = true)
        }
        Decision.ALLOW -> Unit
    }

    // Краевой случай A: модель выдумала инструмент, которого нет.
    val fn = toolFns[toolUse.name]
    if (fn == null) {
        val msg = "Ошибка: инструмент '${toolUse.name}' не зарегистрирован. Доступны: ${toolFns.keys}"
        log.warn("⚠  {}", msg)
        return ToolResultBlock(toolUse.id, msg, isError = true)
    }

    return try {
        // Краевой случай G: повисший инструмент. Выполняем в отдельном потоке и ждём
        // не дольше toolTimeoutMs — иначе один зависший вызов останавливает всего агента.
        val future = toolExecutor.submit(Callable { fn(toolUse.input) })
        val raw = try {
            future.get(config.toolTimeoutMs, TimeUnit.MILLISECONDS)
        } catch (e: TimeoutException) {
            future.cancel(true) // прерываем повисший поток
            throw TimeoutException("инструмент не ответил за ${config.toolTimeoutMs} мс и был прерван")
        } catch (e: ExecutionException) {
            throw e.cause as? Exception ?: e // разворачиваем исключение самого инструмента (случаи B и C)
        }

        // Краевой случай H: гигантский вывод (cat на лог в 100 МБ) раздул бы историю
        // и мгновенно съел окно контекста. Обрезаем, честно помечая, сколько было.
        val output = if (raw.length > config.maxToolOutputChars) {
            raw.take(config.maxToolOutputChars) + "\n[… harness обрезал вывод: было ${raw.length} символов …]"
        } else raw

        if (log.isInfoEnabled) {
            val firstLine = output.lineSequence().first()
            log.info("✓ результат: {}{}", firstLine, if ('\n' in output) " …" else "")
        }
        ToolResultBlock(toolUse.id, output)
    } catch (e: Exception) {
        // Случаи B, C, G: НЕ роняем весь агент — отдаём ошибку модели как обычный результат.
        val msg = "Инструмент ${toolUse.name} упал: ${e::class.simpleName}: ${e.message}"
        log.warn("⚠  {}", msg)
        ToolResultBlock(toolUse.id, msg, isError = true)
    }
}
