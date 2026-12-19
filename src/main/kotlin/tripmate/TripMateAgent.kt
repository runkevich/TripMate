package tripmate

import io.ktor.client.HttpClient
import io.ktor.client.engine.cio.CIO
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.contentType
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

private suspend fun requestOpenAi(body: JsonObject): JsonObject {
    val apiKey = System.getenv("OPENAI_API_KEY")?.takeIf(String::isNotBlank)
        ?: error("OPENAI_API_KEY не задан.")
    val client = HttpClient(CIO)
    try {
        val response = client.post("https://api.openai.com/v1/responses") {
            header("Authorization", "Bearer $apiKey")
            contentType(ContentType.Application.Json)
            setBody(body.toString())
        }
        val responseText = response.bodyAsText().replace(apiKey, "[REDACTED]")
        val parsed = runCatching { Json.parseToJsonElement(responseText).jsonObject }.getOrNull()
        if (response.status.value !in 200..299) {
            val message = parsed?.get("error")?.jsonObject?.get("message")?.jsonPrimitive?.contentOrNull
            error("OpenAI API вернул HTTP ${response.status.value}" + (message?.let { ": $it" } ?: "."))
        }
        return parsed ?: error("Не удалось разобрать ответ OpenAI.")
    } finally {
        client.close()
    }
}

/** Product agent for Day 32. Read tools run immediately; write tools pause for confirmation. */
class TripMateAgent(
    private val service: TripMateService = TripMateService(),
    private val request: suspend (JsonObject) -> JsonObject = ::requestOpenAi,
    private val metrics: TripMateMetricsStore = TripMateMetricsStore(),
    private val reliability: TripMateReliability = TripMateReliability(metrics),
) {
    private val model = System.getenv("TRIPMATE_AGENT_MODEL")?.takeIf(String::isNotBlank) ?: "gpt-4.1"
    private val offline = System.getenv("TRIPMATE_AGENT_OFFLINE") == "true"
    private val pending = ConcurrentHashMap<String, PendingExecution>()
    private val retryCounts = ConcurrentHashMap<String, Int>()
    private val modelTimeoutMs = System.getenv("TRIPMATE_MODEL_TIMEOUT_MS")?.toLongOrNull()?.coerceAtLeast(500) ?: 30_000
    private val maxRetries = System.getenv("TRIPMATE_MODEL_RETRIES")?.toIntOrNull()?.coerceIn(0, 3) ?: 1
    private val injectModelFailure = System.getenv("TRIPMATE_INJECT_MODEL_FAILURE") == "true"
    private val failureInjected = AtomicBoolean(false)

    suspend fun respond(tripId: String, message: String, userKey: String = tripId): TripMateAssistantResponse {
        require(message.isNotBlank() && message.length <= 4_000) { "Введите сообщение длиной до 4000 символов." }
        val trip = service.getTrip(tripId) ?: error("Поездка не найдена.")
        val admission = reliability.acquire(userKey)
        if (!admission.allowed) {
            val requestId = UUID.randomUUID().toString()
            metrics.recordRequest(requestId, tripId, 0, "limited", error = admission.reason)
            return TripMateAssistantResponse(requestId, admission.reason.orEmpty(), trip, emptyList(), null, service.sourcesFor(message), "reliability-guard", true)
        }
        try {
            val cached = reliability.getCached(reliability.key(tripId, message))
            if (cached != null) {
                val requestId = UUID.randomUUID().toString()
                metrics.recordRequest(requestId, tripId, 0, "success", cacheHit = true)
                return cached.copy(requestId = requestId, model = "cache")
            }
            val response = respondUnprotected(tripId, message)
            reliability.putCached(reliability.key(tripId, message), response)
            return response
        } finally {
            reliability.release()
        }
    }

    private suspend fun respondUnprotected(tripId: String, message: String): TripMateAssistantResponse {
        require(message.isNotBlank() && message.length <= 4_000) { "Введите сообщение длиной до 4000 символов." }
        val trip = service.getTrip(tripId) ?: error("Поездка не найдена.")
        val requestId = UUID.randomUUID().toString()
        val startedAt = System.nanoTime()
        if (offline) {
            metrics.recordRequest(requestId, tripId, elapsedMs(startedAt), "fallback", retries = retryCounts.remove(requestId) ?: 0)
            return fallback(requestId, tripId, message, trip).copy(requestId = requestId)
        }
        return try {
            val response = callModel(requestId, tripId, "initial", initialRequest(trip, message))
            val result = continueWithTools(requestId, tripId, response, mutableListOf(), service.sourcesFor(message))
            metrics.recordRequest(requestId, tripId, elapsedMs(startedAt), "success", retries = retryCounts.remove(requestId) ?: 0)
            result.copy(requestId = requestId)
        } catch (failure: Exception) {
            metrics.recordRequest(requestId, tripId, elapsedMs(startedAt), "fallback", retries = retryCounts.remove(requestId) ?: 0, error = failure.message)
            fallback(requestId, tripId, message, trip).copy(requestId = requestId)
        }
    }

    suspend fun confirm(confirmationId: String): TripMateAssistantResponse {
        val waiting = pending.remove(confirmationId) ?: error("Подтверждение не найдено или уже использовано.")
        val requestId = UUID.randomUUID().toString()
        val startedAt = System.nanoTime()
        val execution = executeWrite(requestId, waiting.tripId, waiting.toolName, waiting.arguments, waiting.callId)
        val calls = waiting.calls.toMutableList().apply { add(execution.call) }
        val trip = service.getTrip(waiting.tripId) ?: error("Поездка не найдена.")
        if (waiting.responseId == null) {
            metrics.recordRequest(requestId, waiting.tripId, elapsedMs(startedAt), "success", retries = retryCounts.remove(requestId) ?: 0)
            return TripMateAssistantResponse(requestId, execution.call.result, trip, calls, null, service.sourcesFor(execution.call.result), "offline-fallback", true)
        }
        return runCatching {
            val response = callModel(requestId, waiting.tripId, "after_confirmation", continueRequest(waiting.responseId, waiting.outputsBeforeConfirmation + execution.output))
            val result = continueWithTools(requestId, waiting.tripId, response, calls, service.sourcesFor(execution.call.result))
            metrics.recordRequest(requestId, waiting.tripId, elapsedMs(startedAt), "success", retries = retryCounts.remove(requestId) ?: 0)
            result.copy(requestId = requestId)
        }.getOrElse {
            metrics.recordRequest(requestId, waiting.tripId, elapsedMs(startedAt), "error", retries = retryCounts.remove(requestId) ?: 0, error = it.message)
            TripMateAssistantResponse(
                requestId, "Изменение выполнено, но итоговый ответ модели недоступен: ${it.message ?: "неизвестная ошибка"}", service.getTrip(waiting.tripId)!!, calls, null, emptyList(), model, false,
            )
        }
    }

    private suspend fun continueWithTools(
        requestId: String,
        tripId: String,
        firstResponse: JsonObject,
        calls: MutableList<TripMateToolCall>,
        sources: List<TripMateSource>,
    ): TripMateAssistantResponse {
        var response = firstResponse
        repeat(6) {
            val functionCalls = response["output"]?.jsonArray.orEmpty().mapNotNull { item ->
                item.jsonObject.takeIf { it["type"]?.jsonPrimitive?.contentOrNull == "function_call" }
            }
            if (functionCalls.isEmpty()) {
                val trip = service.getTrip(tripId) ?: error("Поездка не найдена.")
                return TripMateAssistantResponse(UUID.randomUUID().toString(), extractText(response), trip, calls, null, sources, model, false)
            }

            val outputs = mutableListOf<JsonObject>()
            for (functionCall in functionCalls) {
                val name = functionCall["name"]?.jsonPrimitive?.contentOrNull.orEmpty()
                val arguments = functionCall["arguments"]?.jsonPrimitive?.contentOrNull.orEmpty()
                val callId = functionCall["call_id"]?.jsonPrimitive?.contentOrNull.orEmpty()
                if (isWriteTool(name)) {
                    val confirmationId = UUID.randomUUID().toString()
                    val action = TripMatePendingAction(confirmationId, name, actionSummary(name, arguments), arguments)
                    val execution = PendingExecution(tripId, name, arguments, callId, response["id"]?.jsonPrimitive?.contentOrNull, outputs.toList(), calls.toList())
                    metrics.recordToolCall(requestId, tripId, name, 0, "awaiting_confirmation")
                    pending[confirmationId] = execution
                    calls += TripMateToolCall(name, arguments, action.summary, "awaiting_confirmation")
                    val trip = service.getTrip(tripId) ?: error("Поездка не найдена.")
                    return TripMateAssistantResponse(UUID.randomUUID().toString(), "Чтобы изменить маршрут, подтвердите действие: ${action.summary}", trip, calls, action, sources, model, false)
                }
                val execution = executeRead(requestId, tripId, name, arguments, callId)
                calls += execution.call
                outputs += execution.output
            }
            val previousId = response["id"]?.jsonPrimitive?.contentOrNull ?: error("Модель не вернула id ответа.")
            response = callModel(requestId, tripId, "tool_round", continueRequest(previousId, outputs))
        }
        error("TripMate-агент достиг лимита раундов инструментов.")
    }

    private fun initialRequest(trip: TripMateTrip, message: String) = buildJsonObject {
        put("model", model)
        put("instructions", "Ты русскоязычный агент TripMate. Сам выбирай инструменты и их аргументы. Для поиска используй search_places, для ограничения результатов — filter_places, для оценки расходов — calculate_budget. Если нужно изменить или создать маршрут, обязательно вызови write-инструмент и дождись подтверждения пользователя. Не выдумывай места, цены и результаты инструментов. После результатов дай краткий практичный ответ.")
        put("input", "Текущая поездка: ${trip.destination}, ${trip.startDate} — ${trip.endDate}, ${trip.travelers} путешественника, бюджет ${trip.budget} ${trip.currency}, интересы: ${trip.interests.joinToString(", ")}. Маршрут: ${trip.itinerary.joinToString { day -> "день ${day.day}: ${day.activities.joinToString { it.name }}" }}. Запрос пользователя: $message")
        put("tools", toolSchemas())
        put("tool_choice", "auto")
    }

    private fun continueRequest(previousId: String, outputs: List<JsonObject>) = buildJsonObject {
        put("model", model)
        put("previous_response_id", previousId)
        put("input", JsonArray(outputs.map { it as JsonElement }))
        put("tools", toolSchemas())
        put("tool_choice", "auto")
    }

    private fun executeRead(requestId: String, tripId: String, name: String, rawArguments: String, callId: String): ToolExecution {
        val arguments = parse(rawArguments)
        val startedAt = System.nanoTime()
        return runCatching {
            val result = when (name) {
                "search_places" -> {
                    val places = service.searchPlaces(tripId, arguments["query"]?.jsonPrimitive?.contentOrNull.orEmpty(), arguments["category"]?.jsonPrimitive?.contentOrNull, arguments["max_cost"]?.jsonPrimitive?.doubleOrNull)
                    placesJson(places)
                }
                "filter_places" -> {
                    val places = service.filterPlaces(tripId, arguments["place_ids"]?.jsonArray?.mapNotNull { it.jsonPrimitive.contentOrNull }.orEmpty(), arguments["max_cost"]?.jsonPrimitive?.doubleOrNull, arguments["max_duration_minutes"]?.jsonPrimitive?.intOrNull)
                    placesJson(places)
                }
                "calculate_budget" -> budgetJson(service.calculateBudget(tripId))
                "get_trip_summary" -> service.getTrip(tripId)!!.summaryJson().toString()
                else -> error("Неизвестный read-инструмент: $name")
            }
            metrics.recordToolCall(requestId, tripId, name, elapsedMs(startedAt), "success")
            ToolExecution(TripMateToolCall(name, rawArguments, result, "ok"), functionOutput(callId, result))
        }.getOrElse { failure ->
            val result = "Ошибка инструмента $name: ${failure.message ?: "не удалось выполнить"}"
            metrics.recordToolCall(requestId, tripId, name, elapsedMs(startedAt), "error", failure.message)
            ToolExecution(TripMateToolCall(name, rawArguments, result, "error"), functionOutput(callId, result))
        }
    }

    private fun executeWrite(requestId: String, tripId: String, name: String, rawArguments: String, callId: String): ToolExecution {
        val arguments = parse(rawArguments)
        val startedAt = System.nanoTime()
        return runCatching {
            val trip = when (name) {
                "create_itinerary", "update_itinerary" -> service.replaceItineraryDay(
                    tripId,
                    arguments["day"]?.jsonPrimitive?.intOrNull ?: error("Не указан день."),
                    arguments["title"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                    arguments["place_ids"]?.jsonArray?.mapNotNull { it.jsonPrimitive.contentOrNull }.orEmpty(),
                )
                else -> error("Неизвестный write-инструмент: $name")
            }
            val result = "Маршрут обновлён: день ${arguments["day"]?.jsonPrimitive?.intOrNull}."
            metrics.recordToolCall(requestId, tripId, name, elapsedMs(startedAt), "success")
            ToolExecution(TripMateToolCall(name, rawArguments, result, "ok"), functionOutput(callId, trip.summaryJson().toString()))
        }.getOrElse { failure ->
            val result = "Ошибка инструмента $name: ${failure.message ?: "не удалось изменить маршрут"}"
            metrics.recordToolCall(requestId, tripId, name, elapsedMs(startedAt), "error", failure.message)
            ToolExecution(TripMateToolCall(name, rawArguments, result, "error"), functionOutput(callId, result))
        }
    }

    private fun fallback(requestId: String, tripId: String, message: String, trip: TripMateTrip): TripMateAssistantResponse {
        val lower = message.lowercase()
        return when {
            lower.contains("бюджет") || lower.contains("стоим") -> {
                val budget = service.calculateBudget(tripId)
                metrics.recordToolCall(requestId, tripId, "calculate_budget", 0, "success")
                TripMateAssistantResponse(UUID.randomUUID().toString(), "Ориентировочный бюджет: ${budget.total} ${budget.currency}. Активности: ${budget.activities}, еда: ${budget.food}, транспорт: ${budget.transport}.", trip, listOf(TripMateToolCall("calculate_budget", "{}", budgetJson(budget), "ok")), null, service.sourcesFor(message), "offline-fallback", true)
            }
            lower.contains("добав") || lower.contains("замен") || lower.contains("маршрут") -> {
                val args = buildJsonObject { put("day", 3); put("title", "День после изменения планов"); put("place_ids", buildJsonArray { add(JsonPrimitive("national-gallery")); add(JsonPrimitive("coffee-guide")) }) }.toString()
                val id = UUID.randomUUID().toString(); val action = TripMatePendingAction(id, "update_itinerary", "изменить день 3 и добавить Национальную галерею", args)
                metrics.recordToolCall(requestId, tripId, "update_itinerary", 0, "awaiting_confirmation")
                pending[id] = PendingExecution(tripId, "update_itinerary", args, "offline-update", null, emptyList(), emptyList())
                TripMateAssistantResponse(UUID.randomUUID().toString(), "Я подготовил изменение маршрута. Подтвердите его перед сохранением.", trip, listOf(TripMateToolCall("update_itinerary", args, action.summary, "awaiting_confirmation")), action, service.sourcesFor(message), "offline-fallback", true)
            }
            else -> {
                val places = service.searchPlaces(tripId, message)
                metrics.recordToolCall(requestId, tripId, "search_places", 0, "success")
                TripMateAssistantResponse(UUID.randomUUID().toString(), if (places.isEmpty()) "Не нашёл подходящих мест. Уточните интерес или категорию." else "Нашёл: ${places.take(3).joinToString { it.name }}.", trip, listOf(TripMateToolCall("search_places", "{\"query\":\"${message.replace("\"", "\\\"")}\"}", placesJson(places), "ok")), null, service.sourcesFor(message), "offline-fallback", true)
            }
        }
    }

    private fun isWriteTool(name: String) = name == "create_itinerary" || name == "update_itinerary"

    private fun actionSummary(name: String, arguments: String): String {
        val args = parse(arguments)
        val day = args["day"]?.jsonPrimitive?.intOrNull ?: "?"
        return when (name) { "create_itinerary" -> "создать маршрут на день $day"; else -> "изменить маршрут на день $day" }
    }

    private fun extractText(response: JsonObject): String = response["output"]?.jsonArray.orEmpty()
        .flatMap { it.jsonObject["content"]?.jsonArray.orEmpty() }
        .filter { it.jsonObject["type"]?.jsonPrimitive?.contentOrNull == "output_text" }
        .mapNotNull { it.jsonObject["text"]?.jsonPrimitive?.contentOrNull }
        .joinToString("\n")
        .ifBlank { "Модель не вернула текстовый ответ." }

    private suspend fun callModel(requestId: String, tripId: String, phase: String, body: JsonObject): JsonObject {
        var retries = 0
        while (true) {
            val startedAt = System.nanoTime()
            try {
                if (injectModelFailure && failureInjected.compareAndSet(false, true)) error("Тестовый отказ модели")
                val response = withTimeout(modelTimeoutMs) { request(body) }
                val usage = response["usage"]?.jsonObject
                val inputTokens = usage?.intValue("input_tokens") ?: usage?.intValue("prompt_tokens") ?: 0
                val outputTokens = usage?.intValue("output_tokens") ?: usage?.intValue("completion_tokens") ?: 0
                metrics.recordModelCall(requestId, tripId, model, phase, elapsedMs(startedAt), inputTokens, outputTokens, "success")
                retryCounts[requestId] = retries
                return response
            } catch (failure: Exception) {
                metrics.recordModelCall(requestId, tripId, model, phase, elapsedMs(startedAt), 0, 0, "error", failure.message)
                if (retries >= maxRetries) throw failure
                retries += 1
                retryCounts[requestId] = retries
                delay(250L * retries)
            }
        }
    }

    private fun functionOutput(callId: String, result: String) = buildJsonObject { put("type", "function_call_output"); put("call_id", callId); put("output", result) }

    private fun parse(raw: String) = runCatching { Json.parseToJsonElement(raw).jsonObject }.getOrDefault(JsonObject(emptyMap()))

    private fun elapsedMs(startedAt: Long) = (System.nanoTime() - startedAt) / 1_000_000

    private data class ToolExecution(val call: TripMateToolCall, val output: JsonObject)
    private data class PendingExecution(val tripId: String, val toolName: String, val arguments: String, val callId: String, val responseId: String?, val outputsBeforeConfirmation: List<JsonObject>, val calls: List<TripMateToolCall>)
}

private fun JsonObject.intValue(key: String) = this[key]?.jsonPrimitive?.contentOrNull?.toIntOrNull()

private fun toolSchemas() = buildJsonArray {
    add(tool("search_places", "Найти места в каталоге поездки.", buildJsonObject { put("type", "object"); put("properties", buildJsonObject { put("query", buildJsonObject { put("type", "string") }); put("category", buildJsonObject { put("type", "string") }); put("max_cost", buildJsonObject { put("type", "number") }) }); put("required", buildJsonArray { add(JsonPrimitive("query")) }); put("additionalProperties", false) }))
    add(tool("filter_places", "Отфильтровать найденные места по id, цене и длительности.", buildJsonObject { put("type", "object"); put("properties", buildJsonObject { put("place_ids", buildJsonObject { put("type", "array"); put("items", buildJsonObject { put("type", "string") }) }); put("max_cost", buildJsonObject { put("type", "number") }); put("max_duration_minutes", buildJsonObject { put("type", "integer") }) }); put("required", buildJsonArray { add(JsonPrimitive("place_ids")) }); put("additionalProperties", false) }))
    add(tool("calculate_budget", "Посчитать ориентировочный бюджет текущего маршрута.", buildJsonObject { put("type", "object"); put("properties", buildJsonObject {}); put("required", buildJsonArray {}); put("additionalProperties", false) }))
    add(tool("get_trip_summary", "Получить текущий маршрут поездки.", buildJsonObject { put("type", "object"); put("properties", buildJsonObject {}); put("required", buildJsonArray {}); put("additionalProperties", false) }))
    add(tool("create_itinerary", "Создать или заменить план одного дня. Требует подтверждения пользователя.", itinerarySchema()))
    add(tool("update_itinerary", "Изменить существующий план одного дня. Требует подтверждения пользователя.", itinerarySchema()))
}

private fun itinerarySchema() = buildJsonObject { put("type", "object"); put("properties", buildJsonObject { put("day", buildJsonObject { put("type", "integer") }); put("title", buildJsonObject { put("type", "string") }); put("place_ids", buildJsonObject { put("type", "array"); put("items", buildJsonObject { put("type", "string") }) }) }); put("required", buildJsonArray { add(JsonPrimitive("day")); add(JsonPrimitive("place_ids")) }); put("additionalProperties", false) }
private fun tool(name: String, description: String, parameters: JsonObject) = buildJsonObject { put("type", "function"); put("name", name); put("description", description); put("parameters", parameters) }
private fun placesJson(places: List<TripMatePlace>) = JsonArray(places.map { buildJsonObject { put("id", it.id); put("name", it.name); put("category", it.category); put("description", it.description); put("duration_minutes", it.durationMinutes); put("estimated_cost", it.estimatedCost) } }).toString()
private fun budgetJson(budget: TripMateBudget) = buildJsonObject { put("activities", budget.activities); put("food", budget.food); put("transport", budget.transport); put("total", budget.total); put("currency", budget.currency) }.toString()
private fun TripMateTrip.summaryJson() = buildJsonObject { put("destination", destination); put("start_date", startDate); put("end_date", endDate); put("budget", budget); put("currency", currency); put("itinerary", JsonArray(itinerary.map { day -> buildJsonObject { put("day", day.day); put("title", day.title); put("places", JsonArray(day.activities.map { JsonPrimitive(it.name) })) } })) }

