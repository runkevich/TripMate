package tripmate

import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.server.request.receiveText
import io.ktor.server.response.respondText
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

internal fun Route.tripMateRoutes(
    service: TripMateService = TripMateService(),
    metrics: TripMateMetricsStore = TripMateMetricsStore(),
    agent: TripMateAgent = TripMateAgent(service),
    observer: TripMateObserver = TripMateObserver(metrics),
) {
    get("/api/tripmate/health") {
        call.respondText("""{"service":"tripmate","status":"ok","version":"day31"}""", ContentType.Application.Json)
    }
    post("/api/tripmate/trips") {
        val body = parse(call.receiveText())
        runCatching {
            service.createTrip(
                destination = body["destination"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                startDate = body["startDate"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                endDate = body["endDate"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                travelers = body["travelers"]?.jsonPrimitive?.intOrNull ?: 1,
                budget = body["budget"]?.jsonPrimitive?.doubleOrNull ?: 0.0,
                interests = body["interests"]?.jsonArray?.mapNotNull { it.jsonPrimitive.contentOrNull }.orEmpty(),
            )
        }.fold(
            { trip -> call.respondText(trip.toJson().toString(), ContentType.Application.Json, HttpStatusCode.Created) },
            { error -> fail(call, error.message ?: "Не удалось создать поездку.") },
        )
    }
    get("/api/tripmate/trips/{tripId}") {
        val trip = call.parameters["tripId"]?.let(service::getTrip)
        if (trip == null) fail(call, "Поездка не найдена.", HttpStatusCode.NotFound)
        else call.respondText(trip.toJson().toString(), ContentType.Application.Json)
    }
    post("/api/tripmate/trips/{tripId}/surprise") {
        val body = parse(call.receiveText())
        val variant = body["variant"]?.jsonPrimitive?.intOrNull ?: 0
        val day = body["day"]?.jsonPrimitive?.intOrNull
        val maxCost = body["maxCost"]?.jsonPrimitive?.doubleOrNull
        runCatching { service.surprise(call.parameters["tripId"].orEmpty(), variant, day, maxCost) }.fold(
            { plan -> call.respondText(plan.toJson().toString(), ContentType.Application.Json) },
            { error -> fail(call, error.message ?: "Не удалось собрать сюрприз.", HttpStatusCode.BadRequest) },
        )
    }
    post("/api/tripmate/trips/{tripId}/chat") {
        val body = parse(call.receiveText())
        val message = body["message"]?.jsonPrimitive?.contentOrNull.orEmpty().trim()
        if (message.isBlank()) return@post fail(call, "Введите сообщение.")
        runCatching { service.chat(call.parameters["tripId"].orEmpty(), message) }.fold(
            { response -> call.respondText(response.toJson().toString(), ContentType.Application.Json) },
            { error -> fail(call, error.message ?: "Не удалось обработать запрос.", HttpStatusCode.BadGateway) },
        )
    }
    post("/api/tripmate/trips/{tripId}/assistant") {
        val body = parse(call.receiveText())
        val message = body["message"]?.jsonPrimitive?.contentOrNull.orEmpty().trim()
        if (message.isBlank()) return@post fail(call, "Введите сообщение.")
        val userKey = call.request.headers["X-TripMate-User"]?.take(120)?.ifBlank { null } ?: call.parameters["tripId"].orEmpty()
        runCatching { agent.respond(call.parameters["tripId"].orEmpty(), message, userKey) }.fold(
            { response -> call.respondText(response.toJson().toString(), ContentType.Application.Json) },
            { error -> fail(call, error.message ?: "Агент не смог обработать запрос.", HttpStatusCode.BadGateway) },
        )
    }
    post("/api/tripmate/confirm") {
        val body = parse(call.receiveText())
        val confirmationId = body["confirmationId"]?.jsonPrimitive?.contentOrNull.orEmpty()
        if (confirmationId.isBlank()) return@post fail(call, "Нужен confirmationId.")
        runCatching { agent.confirm(confirmationId) }.fold(
            { response -> call.respondText(response.toJson().toString(), ContentType.Application.Json) },
            { error -> fail(call, error.message ?: "Не удалось подтвердить действие.", HttpStatusCode.BadRequest) },
        )
    }
    get("/api/tripmate/monitoring/summary") {
        val hours = call.request.queryParameters["hours"]?.toLongOrNull()?.coerceIn(1, 24 * 30) ?: 24
        call.respondText(metrics.summary(hours).toJson().toString(), ContentType.Application.Json)
    }
    get("/api/tripmate/monitoring/prometheus") {
        val hours = call.request.queryParameters["hours"]?.toLongOrNull()?.coerceIn(1, 24 * 30) ?: 24
        call.respondText(metrics.prometheus(hours), ContentType.Text.Plain)
    }
    get("/api/tripmate/observer/report") {
        val hours = call.request.queryParameters["hours"]?.toLongOrNull()?.coerceIn(1, 24 * 30) ?: 24
        call.respondText(observer.report(hours).toJson().toString(), ContentType.Application.Json)
    }
    post("/api/tripmate/observer/ask") {
        val body = parse(call.receiveText())
        val question = body["question"]?.jsonPrimitive?.contentOrNull.orEmpty().trim()
        val hours = body["hours"]?.jsonPrimitive?.intOrNull?.toLong()?.coerceIn(1, 24 * 30) ?: 24
        if (question.isBlank()) return@post fail(call, "Введите вопрос наблюдателю.")
        call.respondText(buildJsonObject { put("question", question); put("periodHours", hours); put("answer", observer.ask(question, hours)); put("summary", metrics.summary(hours).toJson()) }.toString(), ContentType.Application.Json)
    }
}

private fun parse(raw: String): JsonObject = runCatching { Json.parseToJsonElement(raw).jsonObject }.getOrDefault(JsonObject(emptyMap()))

private suspend fun fail(call: io.ktor.server.application.ApplicationCall, message: String, status: HttpStatusCode = HttpStatusCode.BadRequest) {
    call.respondText(buildJsonObject { put("error", message.take(700)) }.toString(), ContentType.Application.Json, status)
}

internal fun TripMateTrip.toJson() = buildJsonObject {
    put("id", id); put("destination", destination); put("startDate", startDate); put("endDate", endDate); put("travelers", travelers); put("budget", budget); put("currency", currency); put("createdAt", createdAt)
    put("interests", JsonArray(interests.map(::JsonPrimitive)))
    put("itinerary", JsonArray(itinerary.map { day -> buildJsonObject { put("day", day.day); put("title", day.title); put("activities", JsonArray(day.activities.map { activity -> buildJsonObject { put("id", activity.id); put("name", activity.name); put("category", activity.category); put("description", activity.description); put("durationMinutes", activity.durationMinutes); put("estimatedCost", activity.estimatedCost) } })) } }))
}

private fun TripMateChatResponse.toJson() = buildJsonObject {
    put("requestId", requestId); put("answer", answer); put("trip", trip.toJson()); put("model", model); put("usedFallback", usedFallback)
    put("sources", JsonArray(sources.map { source -> buildJsonObject { put("title", source.title); put("type", source.type); put("excerpt", source.excerpt) } }))
}

private fun TripMateAssistantResponse.toJson() = buildJsonObject {
    put("requestId", requestId); put("answer", answer); put("trip", trip.toJson()); put("model", model); put("usedFallback", usedFallback)
    put("toolCalls", JsonArray(toolCalls.map { call -> buildJsonObject { put("name", call.name); put("arguments", call.arguments); put("result", call.result); put("status", call.status) } }))
    pendingAction?.let { action -> put("pendingAction", buildJsonObject { put("confirmationId", action.confirmationId); put("toolName", action.toolName); put("summary", action.summary); put("arguments", action.arguments) }) }
    put("sources", JsonArray(sources.map { source -> buildJsonObject { put("title", source.title); put("type", source.type); put("excerpt", source.excerpt) } }))
}

private fun TripMateSurprisePlan.toJson() = buildJsonObject {
    put("requestId", requestId); put("title", title); put("subtitle", subtitle); put("mood", mood); put("day", day)
    put("activities", JsonArray(activities.map { activity -> buildJsonObject { put("id", activity.id); put("name", activity.name); put("category", activity.category); put("description", activity.description); put("durationMinutes", activity.durationMinutes); put("estimatedCost", activity.estimatedCost) } }))
    put("totalCost", totalCost); put("totalMinutes", totalMinutes); put("budgetShare", budgetShare); put("why", why); put("rainPlan", rainPlan); put("generatedAt", generatedAt)
}

