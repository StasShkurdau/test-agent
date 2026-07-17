/*
 * Main.kt — единая точка входа, диспетчер примеров.
 * ex1..ex3 — офлайн на игрушечной модели, ex4 — настоящий Claude (Ex4RealClaude.kt).
 *
 * Обычно запускается через ./run.sh ex1|ex2|ex3|ex4, но можно и напрямую:
 *   ./gradlew run --args="ex2"
 */
fun main(args: Array<String>) {
    when (args.firstOrNull()) {
        "ex1" -> ex1()
        "ex2" -> ex2()
        "ex3" -> ex3()
        "ex4" -> ex4()
        else -> println("Использование: ./run.sh <ex1|ex2|ex3|ex4>")
    }
}
