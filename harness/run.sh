#!/usr/bin/env bash
# Компилирует и запускает пример. Использование: ./run.sh <ex1|ex2|ex3|ex4>
#   ex1..ex3 — офлайн (без сети и ключа)
#   ex4      — настоящий Claude (нужны ANTHROPIC_API_KEY и один раз сеть для org.json)
set -euo pipefail
cd "$(dirname "$0")"
export PATH="/opt/homebrew/bin:$PATH"   # тут лежит kotlinc после `brew install kotlin`

EX="${1:-}"
mkdir -p build lib

needs_rebuild() {  # $1 = jar; пересобрать, если jar нет или какой-то .kt новее
  [ ! -f "$1" ] || [ -n "$(find . -maxdepth 1 -name '*.kt' -newer "$1" 2>/dev/null)" ]
}

case "$EX" in
  ex1|ex2|ex3)
    JAR=build/offline.jar
    if needs_rebuild "$JAR"; then
      echo "Компилирую офлайн-примеры…"
      kotlinc Harness.kt FakeModel.kt Examples.kt Main.kt -include-runtime -d "$JAR"
    fi
    java -cp "$JAR" MainKt "$EX"
    ;;
  ex4)
    JSON=lib/json-20240303.jar
    if [ ! -f "$JSON" ]; then
      echo "Скачиваю org.json (нужно один раз, только для ex4)…"
      curl -fsSL -o "$JSON" https://repo1.maven.org/maven2/org/json/json/20240303/json-20240303.jar
    fi
    JAR=build/claude.jar
    if needs_rebuild "$JAR"; then
      echo "Компилирую пример с настоящим Claude…"
      kotlinc Harness.kt FakeModel.kt Ex4RealClaude.kt -cp "$JSON" -include-runtime -d "$JAR"
    fi
    java -cp "$JAR:$JSON" Ex4RealClaudeKt
    ;;
  *)
    echo "Использование: ./run.sh <ex1|ex2|ex3|ex4>"
    exit 1
    ;;
esac
