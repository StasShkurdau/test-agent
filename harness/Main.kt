/*
 * Main.kt — точка входа для офлайн-примеров (ex1..ex3).
 * Реальный Claude живёт отдельно в Ex4RealClaude.kt (нужны сеть и ключ).
 *
 * Обычно запускается через ./run.sh ex1|ex2|ex3, но можно и напрямую:
 *   kotlinc Harness.kt FakeModel.kt Examples.kt Main.kt -include-runtime -d build/offline.jar
 *   java -cp build/offline.jar MainKt ex2
 */
fun main(args: Array<String>) {
    when (args.firstOrNull()) {
        "ex1" -> ex1()
        "ex2" -> ex2()
        "ex3" -> ex3()
        else -> println("Использование: ./run.sh <ex1|ex2|ex3|ex4>")
    }
}
