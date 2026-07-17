/*
 * Main.kt — единая точка входа, диспетчер примеров (пакет examples).
 * ex1..ex3 и ex5 — офлайн на игрушечной модели, ex4 — настоящий Claude,
 * ex6 — локальная модель через Ollama.
 *
 * Обычно запускается через ./run.sh ex1|...|ex6, но можно и напрямую:
 *   ./gradlew run --args="ex2"
 * ex4 и ex6 принимают дополнительные аргументы — выбор модели и сценария:
 *   ./run.sh ex4 haiku 3      ./run.sh ex6 llama 3
 */
import examples.ex1
import examples.ex2
import examples.ex3
import examples.ex4
import examples.ex5
import examples.ex6

fun main(args: Array<String>) {
    when (args.firstOrNull()) {
        "ex1" -> ex1()
        "ex2" -> ex2()
        "ex3" -> ex3()
        "ex4" -> ex4(args.drop(1))
        "ex5" -> ex5()
        "ex6" -> ex6(args.drop(1))
        else -> println("Использование: ./run.sh <ex1|ex2|ex3|ex4|ex5|ex6>")
    }
}
