package tripmate

import java.time.Duration
import java.time.Instant
import java.util.Locale
import java.util.concurrent.ConcurrentLinkedQueue
import kotlin.math.ceil

data class TripMateModelMetric(
    val at: Instant,
    val requestId: String,
    val tripId: String,
    val model: String,
    val phase: String,
    val latencyMs: Long,
    val inputTokens: Int,
    val outputTokens: Int,
    val totalTokens: Int,
    val estimatedCostUsd: Double,
    val status: String,
    val error: String?,
)

data class TripMateToolMetric(
    val at: Instant,
    val requestId: String,
    val tripId: String,
    val tool: String,
    val latencyMs: Long,
    val status: String,
    val error: String?,
)

data class TripMateRequestMetric(
    val at: Instant,
    val requestId: String,
    val tripId: String,
    val latencyMs: Long,
    val status: String,
    val retries: Int,
    val cacheHit: Boolean,
    val error: String?,
)

data class TripMateMetricsSummary(
    val from: Instant,
    val to: Instant,
    val requestCount: Int,
    val successfulRequests: Int,
    val fallbackRequests: Int,
    val limitedRequests: Int,
    val cacheHits: Int,
    val cacheHitRate: Double,
    val errorCount: Int,
    val errorRate: Double,
    val averageRequestLatencyMs: Long,
    val p95RequestLatencyMs: Long,
    val totalInputTokens: Int,
    val totalOutputTokens: Int,
    val totalTokens: Int,
    val estimatedCostUsd: Double,
    val modelCalls: Int,
    val toolCalls: Map<String, Int>,
    val toolErrors: Map<String, Int>,
    val slowestRequests: List<TripMateRequestMetric>,
    val recentErrors: List<String>,
)

class TripMateMetricsStore(
    private val inputUsdPerMillion: Double = System.getenv("TRIPMATE_INPUT_USD_PER_1M")?.toDoubleOrNull() ?: 2.0,
    private val outputUsdPerMillion: Double = System.getenv("TRIPMATE_OUTPUT_USD_PER_1M")?.toDoubleOrNull() ?: 8.0,
) {
    private val modelMetrics = ConcurrentLinkedQueue<TripMateModelMetric>()
    private val toolMetrics = ConcurrentLinkedQueue<TripMateToolMetric>()
    private val requestMetrics = ConcurrentLinkedQueue<TripMateRequestMetric>()

    fun recordModelCall(requestId: String, tripId: String, model: String, phase: String, latencyMs: Long, inputTokens: Int, outputTokens: Int, status: String, error: String? = null) {
        val total = inputTokens + outputTokens
        val cost = inputTokens / 1_000_000.0 * inputUsdPerMillion + outputTokens / 1_000_000.0 * outputUsdPerMillion
        modelMetrics += TripMateModelMetric(Instant.now(), requestId, tripId, model, phase, latencyMs, inputTokens, outputTokens, total, cost, status, error?.take(500))
    }

    fun recordToolCall(requestId: String, tripId: String, tool: String, latencyMs: Long, status: String, error: String? = null) {
        toolMetrics += TripMateToolMetric(Instant.now(), requestId, tripId, tool, latencyMs, status, error?.take(500))
    }

    fun recordRequest(requestId: String, tripId: String, latencyMs: Long, status: String, retries: Int = 0, cacheHit: Boolean = false, error: String? = null) {
        requestMetrics += TripMateRequestMetric(Instant.now(), requestId, tripId, latencyMs, status, retries, cacheHit, error?.take(500))
    }

    fun summary(hours: Long = 24, now: Instant = Instant.now()): TripMateMetricsSummary {
        val from = now.minus(Duration.ofHours(hours.coerceIn(1, 24 * 30)))
        val requests = requestMetrics.filter { it.at >= from && it.at <= now }
        val models = modelMetrics.filter { it.at >= from && it.at <= now }
        val tools = toolMetrics.filter { it.at >= from && it.at <= now }
        val latencies = requests.map { it.latencyMs }.sorted()
        val errors = requests.filter { it.status == "error" }
        return TripMateMetricsSummary(
            from, now, requests.size, requests.count { it.status == "success" }, requests.count { it.status == "fallback" }, requests.count { it.status == "limited" }, requests.count { it.cacheHit },
            if (requests.isEmpty()) 0.0 else requests.count { it.cacheHit }.toDouble() / requests.size, errors.size, if (requests.isEmpty()) 0.0 else errors.size.toDouble() / requests.size, latencies.averageOrZero().toLong(), percentile(latencies, .95),
            models.sumOf { it.inputTokens }, models.sumOf { it.outputTokens }, models.sumOf { it.totalTokens }, models.sumOf { it.estimatedCostUsd }, models.size,
            tools.groupingBy { it.tool }.eachCount(), tools.filter { it.status == "error" }.groupingBy { it.tool }.eachCount(),
            requests.sortedByDescending { it.latencyMs }.take(5), errors.sortedByDescending { it.at }.take(10).mapNotNull { it.error },
        )
    }

    fun prometheus(hours: Long = 24): String {
        val s = summary(hours)
        val lines = mutableListOf(
            "# HELP tripmate_assistant_requests_total Total assistant requests.",
            "# TYPE tripmate_assistant_requests_total counter",
            "tripmate_assistant_requests_total ${s.requestCount}",
            "tripmate_assistant_requests_success_total ${s.successfulRequests}",
            "tripmate_assistant_requests_fallback_total ${s.fallbackRequests}",
            "tripmate_assistant_requests_limited_total ${s.limitedRequests}",
            "tripmate_assistant_requests_error_total ${s.errorCount}",
            "tripmate_cache_hits_total ${s.cacheHits}",
            "tripmate_cache_hit_rate ${String.format(Locale.US, "%.8f", s.cacheHitRate)}",
            "tripmate_assistant_request_latency_ms_avg ${s.averageRequestLatencyMs}",
            "tripmate_assistant_request_latency_ms_p95 ${s.p95RequestLatencyMs}",
            "tripmate_model_calls_total ${s.modelCalls}",
            "tripmate_model_input_tokens_total ${s.totalInputTokens}",
            "tripmate_model_output_tokens_total ${s.totalOutputTokens}",
            "tripmate_model_cost_usd_total ${String.format(Locale.US, "%.8f", s.estimatedCostUsd)}",
        )
        s.toolCalls.forEach { (tool, count) -> lines += "tripmate_tool_calls_total{tool=\"${label(tool)}\"} $count" }
        s.toolErrors.forEach { (tool, count) -> lines += "tripmate_tool_errors_total{tool=\"${label(tool)}\"} $count" }
        return lines.joinToString("\n") + "\n"
    }

    private fun percentile(values: List<Long>, p: Double): Long {
        if (values.isEmpty()) return 0
        return values[(ceil(values.size * p).toInt() - 1).coerceIn(0, values.lastIndex)]
    }

    private fun List<Long>.averageOrZero() = if (isEmpty()) 0.0 else average()
    private fun label(value: String) = value.replace("\\", "\\\\").replace("\"", "\\\"")
}

