#!/usr/bin/env sh
set -eu

BASE_URL="${TRIPMATE_BASE_URL:-http://127.0.0.1:8080}"
trip="$(curl --fail --silent -X POST "$BASE_URL/api/tripmate/trips" \
  -H 'Content-Type: application/json' \
  -d '{"destination":"Прага","startDate":"2027-05-14","endDate":"2027-05-17","travelers":2,"budget":600,"interests":["архитектура","музеи"]}')"
trip_id="$(printf '%s' "$trip" | grep -o '"id":"[^"]*"' | head -1 | cut -d '"' -f4)"
test -n "$trip_id"

budget="$(curl --fail --silent -X POST "$BASE_URL/api/tripmate/trips/$trip_id/assistant" \
  -H 'Content-Type: application/json' \
  -d '{"message":"Посчитай бюджет поездки"}')"
echo "$budget" | grep -q 'calculate_budget'

pending="$(curl --fail --silent -X POST "$BASE_URL/api/tripmate/trips/$trip_id/assistant" \
  -H 'Content-Type: application/json' \
  -d '{"message":"Добавь музей в маршрут"}')"
confirmation_id="$(printf '%s' "$pending" | grep -o '"confirmationId":"[^"]*"' | head -1 | cut -d '"' -f4)"
test -n "$confirmation_id"
echo "$pending" | grep -q 'awaiting_confirmation'

confirmed="$(curl --fail --silent -X POST "$BASE_URL/api/tripmate/confirm" \
  -H 'Content-Type: application/json' \
  -d "{\"confirmationId\":\"$confirmation_id\"}")"
echo "$confirmed" | grep -q '"status":"ok"'
echo "TripMate agent smoke test passed: $trip_id"

