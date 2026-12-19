package tripmate

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.time.Instant

data class TripMateObserverReport(
    val generatedAt: String,
    val periodHours: Long,
    val summary: TripMateMetricsSummary,
    val report: String,
    val alert: Boolean,
    val alerts: List<String>,
)

class TripMateObserver(private val metrics: TripMateMetricsStore) {
    private val dailyBudgetUsd = System.getenv("TRIPMATE_DAILY_BUDGET_USD")?.toDoubleOrNull() ?: 5.0
    private val errorRateLimit = System.getenv("TRIPMATE_ERROR_RATE_ALERT")?.toDoubleOrNull() ?: .10

    fun report(hours: Long): TripMateObserverReport {
        val summary = metrics.summary(hours)
        val alerts = buildList {
            if (summary.estimatedCostUsd > dailyBudgetUsd) add("Расход выше дневного бюджета ${"%.2f".format(dailyBudgetUsd)} USD.")
            if (summary.errorRate > errorRateLimit) add("Доля ошибок выше порога ${"%.1f".format(errorRateLimit * 100)}%.")
        }
        return TripMateObserverReport(Instant.now().toString(), hours, summary, deterministicReport(summary, hours, alerts), alerts.isNotEmpty(), alerts)
    }

    fun ask(question: String, hours: Long): String {
        require(question.isNotBlank() && question.length <= 1_000) { "Введите вопрос длиной до 1000 символов." }
        val summary = metrics.summary(hours)
        val tools = summary.toolCalls.entries.sortedByDescending { it.value }.take(3).joinToString { "${it.key}: ${it.value}" }.ifBlank { "нет вызовов" }
        return "По данным monitoring API за $hours ч.: ${summary.requestCount} запросов, расход ${"%.4f".format(summary.estimatedCostUsd)} USD, ошибок ${summary.errorCount} (${"%.1f".format(summary.errorRate * 100)}%), инструменты: $tools. Вопрос: $question"
    }

    private fun deterministicReport(summary: TripMateMetricsSummary, hours: Long, alerts: List<String>): String {
        val tools = summary.toolCalls.entries.sortedByDescending { it.value }.take(3).joinToString { "${it.key}: ${it.value}" }.ifBlank { "нет вызовов" }
        val slow = summary.slowestRequests.firstOrNull()?.let { "самый медленный запрос ${it.requestId} — ${it.latencyMs} мс" } ?: "медленных запросов нет"
        return "За последние $hours ч. обработано ${summary.requestCount} запросов. Расход: ${"%.4f".format(summary.estimatedCostUsd)} USD, токены: ${summary.totalTokens} (input ${summary.totalInputTokens}, output ${summary.totalOutputTokens}). Средняя задержка ${summary.averageRequestLatencyMs} мс, p95 ${summary.p95RequestLatencyMs} мс; ошибок ${summary.errorCount} (${"%.1f".format(summary.errorRate * 100)}%), ограничено ${summary.limitedRequests}. Cache hit rate ${"%.1f".format(summary.cacheHitRate * 100)}%. Инструменты: $tools. $slow.${if (alerts.isNotEmpty()) " Алерты: ${alerts.joinToString(" ")}" else ""}"
    }
}

fun TripMateMetricsSummary.toJson() = buildJsonObject {
    put("from", from.toString()); put("to", to.toString()); put("requestCount", requestCount); put("successfulRequests", successfulRequests); put("fallbackRequests", fallbackRequests); put("limitedRequests", limitedRequests); put("cacheHits", cacheHits); put("cacheHitRate", cacheHitRate); put("errorCount", errorCount); put("errorRate", errorRate)
    put("averageRequestLatencyMs", averageRequestLatencyMs); put("p95RequestLatencyMs", p95RequestLatencyMs); put("totalInputTokens", totalInputTokens); put("totalOutputTokens", totalOutputTokens); put("totalTokens", totalTokens); put("estimatedCostUsd", estimatedCostUsd); put("modelCalls", modelCalls)
    put("toolCalls", buildJsonObject { toolCalls.forEach { (name, count) -> put(name, count) } }); put("toolErrors", buildJsonObject { toolErrors.forEach { (name, count) -> put(name, count) } })
    put("slowestRequests", JsonArray(slowestRequests.map { request -> buildJsonObject { put("requestId", request.requestId); put("tripId", request.tripId); put("latencyMs", request.latencyMs); put("status", request.status); request.error?.let { put("error", it) } } }))
    put("recentErrors", JsonArray(recentErrors.map(::JsonPrimitive)))
}

fun TripMateObserverReport.toJson() = buildJsonObject {
    put("generatedAt", generatedAt); put("periodHours", periodHours); put("summary", summary.toJson()); put("report", report); put("alert", alert); put("alerts", JsonArray(alerts.map(::JsonPrimitive)))
}

