package model

/** Описание инструмента — то, что ВИДИТ модель (JSON-схема). */
data class Tool(val name: String, val description: String, val inputSchema: Map<String, Any?>)

/** Реализация инструмента — функция (аргументы) -> строка-результат. Может бросить исключение. */
typealias ToolFn = (args: Map<String, Any?>) -> String
