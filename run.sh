#!/usr/bin/env bash
# Пересобирает проект (Gradle сам понимает, что изменилось) и запускает пример.
# Использование: ./run.sh <ex1|ex2|ex3|ex4|ex5|ex6> [аргументы]
#   ex1..ex3, ex5 — офлайн (без сети и ключа)
#   ex4           — настоящий Claude (нужен ключ в local.properties или ANTHROPIC_API_KEY);
#                   принимает модель и сценарий: ./run.sh ex4 haiku 3
#   ex6           — локальная модель через Ollama (без ключа; нужен ollama serve);
#                   принимает модель и сценарий: ./run.sh ex6 llama 3
set -euo pipefail
cd "$(dirname "$0")"

EX="${1:-}"
case "$EX" in
  ex1|ex2|ex3|ex4|ex5|ex6)
    exec ./gradlew --quiet --console=plain run --args="$*"
    ;;
  *)
    echo "Использование: ./run.sh <ex1|ex2|ex3|ex4|ex5|ex6> [аргументы ex4/ex6: модель, сценарий]"
    exit 1
    ;;
esac
