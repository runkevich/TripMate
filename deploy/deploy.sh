#!/usr/bin/env sh
set -eu

cd "$(dirname "$0")"
test -f .env || { echo "deploy/.env не найден. Скопируйте .env.example и задайте секреты на VPS." >&2; exit 1; }
docker compose up -d --build --remove-orphans
docker compose ps
curl --fail --silent --show-error http://127.0.0.1:8080/api/tripmate/health
echo

