package harness

/** Конфиг harness — все предохранители в одном месте. */
data class HarnessConfig(
    val maxIterations: Int = 10,                  // предохранитель №1: от бесконечного цикла
    val maxRepeatedCalls: Int = 3,                // предохранитель №2: тот же вызов с теми же аргументами N раз
    val toolTimeoutMs: Long = 30_000,             // предохранитель №3: повисший инструмент
    val maxToolOutputChars: Int = 4_000,          // предохранитель №4: гигантский вывод не раздувает историю
    val maxHistoryMessages: Int = Int.MAX_VALUE,  // окно контекста: сколько сообщений видит модель
    val permissions: Permissions = Permissions(), // права: по умолчанию всё разрешено (для учебных примеров)
    val verbose: Boolean = true,
)
