package examples

/** Печатает заголовок кейса — общий помощник для ex3 и ex5. */
internal fun scenario(title: String) {
    println("\n" + "=".repeat(70))
    println("КЕЙС: $title")
    println("=".repeat(70))
}
