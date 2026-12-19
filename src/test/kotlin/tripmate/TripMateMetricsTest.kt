package tripmate

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class TripMateMetricsTest {
    @Test
    fun aggregatesCacheAndToolMetrics() {
        val metrics = TripMateMetricsStore()
        metrics.recordRequest("r1", "trip", 100, "success")
        metrics.recordRequest("r2", "trip", 0, "success", cacheHit = true)
        metrics.recordRequest("r3", "trip", 0, "limited")
        metrics.recordToolCall("r1", "trip", "calculate_budget", 4, "success")

        val summary = metrics.summary(24)

        assertEquals(3, summary.requestCount)
        assertEquals(1, summary.cacheHits)
        assertEquals(1, summary.limitedRequests)
        assertEquals(1, summary.toolCalls["calculate_budget"])
        assertTrue(metrics.prometheus().contains("tripmate_cache_hit_rate"))
    }
}

