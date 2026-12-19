package tripmate

import io.ktor.client.HttpClient
import io.ktor.client.engine.cio.CIO
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.contentType
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

class TripMateObserverScheduler(private val observer: TripMateObserver) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val token = System.getenv("TELEGRAM_BOT_TOKEN")?.takeIf(String::isNotBlank)
    private val chatId = System.getenv("TRIPMATE_REPORT_CHAT_ID")?.takeIf(String::isNotBlank)
    private val intervalMinutes = System.getenv("TRIPMATE_REPORT_INTERVAL_MINUTES")?.toLongOrNull()?.coerceAtLeast(1)

    fun start() {
        if (token == null || chatId == null || intervalMinutes == null) return
        scope.launch {
            while (isActive) {
                delay(intervalMinutes * 60_000)
                runCatching { observer.report(24) }.onSuccess { send(it) }
            }
        }
    }

    private suspend fun send(report: TripMateObserverReport) {
        val text = buildString { append("TripMate · отчёт за 24 ч.\n"); append(report.report); if (report.alerts.isNotEmpty()) append("\n\n⚠️ ${report.alerts.joinToString("\n")}") }.take(3_900)
        HttpClient(CIO).use { client ->
            client.post("https://api.telegram.org/bot$token/sendMessage") {
                contentType(ContentType.Application.Json)
                setBody(buildJsonObject { put("chat_id", chatId); put("text", text) }.toString())
            }
        }
    }
}

