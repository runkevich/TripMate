package tripmate

import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.withTimeoutOrNull
import java.time.LocalDate
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

data class TripMateAdmission(val allowed: Boolean, val reason: String? = null)

class TripMateReliability(private val metrics: TripMateMetricsStore) {
    private val perUserDailyLimit = System.getenv("TRIPMATE_USER_DAILY_LIMIT")?.toIntOrNull()?.coerceAtLeast(1) ?: 30
    private val dailyBudgetUsd = System.getenv("TRIPMATE_DAILY_BUDGET_USD")?.toDoubleOrNull() ?: 5.0
    private val maxConcurrent = System.getenv("TRIPMATE_MAX_CONCURRENT")?.toIntOrNull()?.coerceIn(1, 64) ?: 4
    private val queueTimeoutMs = System.getenv("TRIPMATE_QUEUE_TIMEOUT_MS")?.toLongOrNull()?.coerceAtLeast(100) ?: 5_000
    private val cacheTtlMs = System.getenv("TRIPMATE_CACHE_TTL_MS")?.toLongOrNull()?.coerceAtLeast(1_000) ?: 10 * 60_000L
    private val semaphore = Semaphore(maxConcurrent)
    private val dailyCounters = ConcurrentHashMap<String, AtomicInteger>()
    private val cache = ConcurrentHashMap<String, CacheEntry>()

    suspend fun acquire(userKey: String): TripMateAdmission {
        val counterKey = "$userKey:${LocalDate.now()}"
        val counter = dailyCounters.computeIfAbsent(counterKey) { AtomicInteger() }
        if (counter.incrementAndGet() > perUserDailyLimit) return TripMateAdmission(false, "Дневной лимит запросов исчерпан. Попробуйте завтра.")
        if (metrics.summary(24).estimatedCostUsd >= dailyBudgetUsd) return TripMateAdmission(false, "Дневной бюджет AI исчерпан. Новые запросы временно остановлены.")
        if (withTimeoutOrNull(queueTimeoutMs) { semaphore.acquire(); true } != true) return TripMateAdmission(false, "Сервис занят: очередь запросов переполнена. Повторите через несколько секунд.")
        return TripMateAdmission(true)
    }

    fun release() = semaphore.release()

    fun key(tripId: String, message: String): String = "$tripId:${message.trim().lowercase().replace(Regex("\\s+"), " ")}"

    fun getCached(key: String): TripMateAssistantResponse? {
        val entry = cache[key] ?: return null
        if (System.currentTimeMillis() - entry.createdAt > cacheTtlMs) {
            cache.remove(key, entry)
            return null
        }
        return entry.response
    }

    fun putCached(key: String, response: TripMateAssistantResponse) {
        if (response.pendingAction == null) cache[key] = CacheEntry(System.currentTimeMillis(), response)
    }

    private data class CacheEntry(val createdAt: Long, val response: TripMateAssistantResponse)
}

