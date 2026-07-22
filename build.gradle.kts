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

    // логирование: slf4j — фасад (API), logback — реализация.
    // Уровень и формат вывода настраиваются в src/main/resources/logback.xml —
    // это и есть «конфиг приложения», которым регулируется вся диагностика harness.
    implementation("org.slf4j:slf4j-api:2.0.16")
    runtimeOnly("ch.qos.logback:logback-classic:1.5.18")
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
