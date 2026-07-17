#!/usr/bin/env bash
# Пересобирает проект (Gradle сам понимает, что изменилось) и запускает пример.
# Использование: ./run.sh <ex1|ex2|ex3|ex4>
#   ex1..ex3 — офлайн (без сети и ключа)
#   ex4      — настоящий Claude (нужен ANTHROPIC_API_KEY)
set -euo pipefail
cd "$(dirname "$0")"

EX="${1:-}"
case "$EX" in
  ex1|ex2|ex3|ex4)
    exec ./gradlew --quiet --console=plain run --args="$EX"
    ;;
  *)
    echo "Использование: ./run.sh <ex1|ex2|ex3|ex4>"
    exit 1
    ;;
esac
