#!/usr/bin/env sh
set -eu

BASE_URL="${TRIPMATE_BASE_URL:-http://127.0.0.1:8080}"
TRIPMATE_BASE_URL="$BASE_URL" sh scripts/tripmate_agent_smoke.sh

summary="$(curl --fail --silent "$BASE_URL/api/tripmate/monitoring/summary?hours=24")"
echo "$summary" | grep -q 'toolCalls'
prometheus="$(curl --fail --silent "$BASE_URL/api/tripmate/monitoring/prometheus?hours=24")"
echo "$prometheus" | grep -q 'tripmate_assistant_requests_total'
echo "$prometheus" | grep -q 'tripmate_tool_calls_total'
observer="$(curl --fail --silent -X POST "$BASE_URL/api/tripmate/observer/ask" \
  -H 'Content-Type: application/json' \
  -d '{"question":"Какие инструменты вызываются чаще всего?","hours":24}')"
echo "$observer" | grep -q 'answer'
echo "TripMate monitoring smoke test passed"

