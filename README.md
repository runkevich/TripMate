# TripMate

Standalone-монорепозиторий проекта AI Advent — День 31: backend, web-клиент, Expo-мобильное приложение и общий TypeScript API-клиент.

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

## Структура

- `src/main/kotlin/tripmate` — Ktor API, каталог, маршрут и AI-помощник
- `src/main/resources/web/tripmate` — встроенный web-интерфейс
- `apps/web` — Vite web-клиент
- `apps/mobile` — Expo-приложение
- `packages/contracts` — общие TypeScript-типы
- `packages/api-client` — общий клиент API
- `deploy` — Docker Compose, Caddy и скрипт деплоя

## API

- `GET /api/tripmate/health`
- `POST /api/tripmate/trips`
- `GET /api/tripmate/trips/{id}`
- `POST /api/tripmate/trips/{id}/chat`

## Деплой

Скопируйте `deploy/.env.example` в `deploy/.env`, задайте секреты на VPS и выполните:

```bash
./deploy/deploy.sh
```

GitHub Actions настроен на деплой при push в `main` через SSH secrets.
