import io.ktor.server.engine.embeddedServer
import io.ktor.server.http.content.staticResources
import io.ktor.server.netty.Netty
import io.ktor.server.response.respondRedirect
import io.ktor.server.routing.get
import io.ktor.server.routing.routing
import tripmate.tripMateRoutes

private val host = System.getenv("HOST")?.takeIf(String::isNotBlank) ?: "127.0.0.1"
private val port = System.getenv("PORT")?.toIntOrNull()?.takeIf { it in 1024..65535 } ?: 8080

fun main() {
    println("TripMate is available at http://$host:$port/tripmate/")
    val metrics = tripmate.TripMateMetricsStore()
    val service = tripmate.TripMateService()
    val agent = tripmate.TripMateAgent(service, metrics = metrics)
    val observer = tripmate.TripMateObserver(metrics)
    tripmate.TripMateObserverScheduler(observer).start()
    embeddedServer(Netty, host = host, port = port) {
        routing {
            get("/") { call.respondRedirect("/tripmate/") }
            staticResources("/", "web")
            tripMateRoutes(service, metrics, agent, observer)
        }
    }.start(wait = true)
}
