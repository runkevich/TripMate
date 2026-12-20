# TripMate

Standalone-монорепозиторий проекта AI Advent — Дни 31–33: backend, web-клиент, Expo-мобильное приложение, агент, наблюдаемость и общий TypeScript API-клиент.

TripMate создаёт маршрут по Праге и отвечает на вопросы о поездке. AI-контекст собирается из текущего маршрута, каталога мест и встроенного путеводителя. При недоступном OpenAI сервис использует безопасный offline fallback.

## Быстрый старт

### Backend и встроенный web-клиент

```bash
TRIPMATE_OFFLINE=true ./gradlew run
```

Откройте [http://127.0.0.1:8080/tripmate/](http://127.0.0.1:8080/tripmate/).

Для ответов через OpenAI задайте `OPENAI_API_KEY` и при необходимости `TRIPMATE_MODEL`.

### Отдельный web-клиент и мобильное приложение

```bash
npm install
npm run web:dev
npm run mobile:start
```

Для физического устройства укажите адрес backend в локальной сети:

```bash
EXPO_PUBLIC_API_URL=http://192.168.1.10:8080 npm run mobile:start
```

### Smoke-тест

```bash
TRIPMATE_BASE_URL=http://127.0.0.1:8080 sh scripts/tripmate_smoke.sh
```

### Агент TripMate

TripMate поддерживает агентский endpoint `/api/tripmate/trips/{id}/assistant`. Модель может вызвать инструменты поиска, фильтрации, расчёта бюджета, сводки поездки и изменения маршрута. Write-операции возвращают `pendingAction` и `confirmationId` и сохраняются только после подтверждения пользователя через `/api/tripmate/confirm`.

Для воспроизводимого локального сценария без внешней модели:

```bash
TRIPMATE_AGENT_OFFLINE=true HOST=127.0.0.1 PORT=8080 ./gradlew runWeb
TRIPMATE_BASE_URL=http://127.0.0.1:8080 sh scripts/tripmate_agent_smoke.sh
```

В обычном режиме агент использует `TRIPMATE_AGENT_MODEL` или модель `gpt-4.1`; ключ остаётся на backend и не передаётся клиенту.

### Мониторинг и observer · День 33

TripMate записывает latency, токены, стоимость, ошибки, fallback-запросы и вызовы инструментов. Доступны JSON-сводка, Prometheus exposition и observer API:

```bash
curl http://127.0.0.1:8080/api/tripmate/monitoring/summary?hours=24
curl http://127.0.0.1:8080/api/tripmate/monitoring/prometheus?hours=24
curl http://127.0.0.1:8080/api/tripmate/observer/report?hours=24
curl -X POST http://127.0.0.1:8080/api/tripmate/observer/ask \
  -H 'Content-Type: application/json' \
  -d '{"question":"Какие инструменты вызываются чаще всего?","hours":24}'
```

Prometheus и Grafana запускаются на том же VPS через Compose:

```bash
cd deploy
docker compose up -d --build
```

Grafana получает dashboard `TripMate AI Overview`. Для расписания отчётов в Telegram задайте `TELEGRAM_BOT_TOKEN`, `TRIPMATE_REPORT_CHAT_ID` и `TRIPMATE_REPORT_INTERVAL_MINUTES` в `deploy/.env`.

### Надёжность и стоимость · День 34

TripMate применяет TTL-кэш повторных запросов, дневной лимит на пользователя, дневной бюджет, ограниченную очередь, таймаут модели, повторную попытку и fallback-ответ при отказе модели. Параметры находятся в `deploy/.env.example`; для тестового отказа используется `TRIPMATE_INJECT_MODEL_FAILURE=true`.

Нагрузочный прогон выполняет параллельные одинаковые запросы и сравнивает сводку до/после:

```bash
TRIPMATE_AGENT_OFFLINE=true HOST=127.0.0.1 PORT=8080 ./gradlew run
TRIPMATE_BASE_URL=http://127.0.0.1:8080 DAY34_REQUESTS=24 DAY34_WORKERS=8 \
  python3 scripts/day34_load_test.py
```

В результате видны `cacheHitsAdded`, `limitedAdded`, средняя и p95 latency, а также метрики до/после. При исчерпании лимита пользователь получает объяснение причины, а не пустой ответ.

### TripMate Surprise · День 35

Режим «Удиви меня» собирает из каталога поездки маленькое приключение на выбранный день: настроение, три остановки, длительность, стоимость, причину выбора и план на случай дождя. Кнопка доступна в web и mobile-клиентах, а повторный клик выдаёт следующий вариант.

```bash
curl -X POST http://127.0.0.1:8080/api/tripmate/trips/<trip-id>/surprise \
  -H 'Content-Type: application/json' \
  -d '{"variant":0}'
```

## Структура

- `src/main/kotlin/tripmate` — Ktor API, каталог, маршрут и AI-помощник
- `src/main/resources/web/tripmate` — встроенный web-интерфейс
- `apps/web` — Vite web-клиент
- `apps/mobile` — Expo-приложение
- `packages/contracts` — общие TypeScript-типы
- `packages/api-client` — общий клиент API
- `deploy` — Docker Compose, Caddy и скрипт деплоя
- `deploy/monitoring` — Prometheus-конфиг, Grafana datasource и dashboard

## API

- `GET /api/tripmate/health`
- `POST /api/tripmate/trips`
- `GET /api/tripmate/trips/{id}`
- `POST /api/tripmate/trips/{id}/surprise`
- `POST /api/tripmate/trips/{id}/chat`
- `POST /api/tripmate/trips/{id}/assistant`
- `POST /api/tripmate/confirm`

## Деплой

Скопируйте `deploy/.env.example` в `deploy/.env`, задайте секреты на VPS и выполните:

```bash
./deploy/deploy.sh
```

GitHub Actions настроен на деплой при push в `main` через SSH secrets.
