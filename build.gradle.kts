plugins {
    kotlin("jvm") version "2.4.10"
    application
}

repositories {
    mavenCentral()
}

dependencies {
    // крошечная библиотека для JSON — нужна только адаптеру к реальному Claude (ex4)
    implementation("org.json:json:20240303")
}

kotlin {
    jvmToolchain(21)
}

application {
    mainClass = "MainKt"
}

// Пробрасываем stdin в программу: сценарий ex4 №4 (permissions: ASK)
// спрашивает подтверждение y/n прямо в консоли.
tasks.named<JavaExec>("run") {
    standardInput = System.`in`
}
