package tripmate

import java.time.Instant
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

class TripMateService(
    private val catalog: TripMateCatalog = TripMateCatalog(),
    private val completion: TripMateOpenAiCompletionClient = TripMateOpenAiCompletionClient(System.getenv("TRIPMATE_MODEL")?.takeIf(String::isNotBlank) ?: "gpt-4.1"),
) {
    private val trips = ConcurrentHashMap<String, TripMateTrip>()
    private val offline = System.getenv("TRIPMATE_OFFLINE") == "true"

    fun createTrip(destination: String, startDate: String, endDate: String, travelers: Int, budget: Double, interests: List<String>): TripMateTrip {
        require(destination.isNotBlank()) { "Укажите направление поездки." }
        require(startDate.isNotBlank() && endDate.isNotBlank()) { "Укажите даты поездки." }
        require(travelers in 1..12) { "Количество путешественников должно быть от 1 до 12." }
        require(budget >= 0.0) { "Бюджет не может быть отрицательным." }
        val trip = TripMateTrip(
            id = UUID.randomUUID().toString(), destination = destination.trim(), startDate = startDate.trim(), endDate = endDate.trim(),
            travelers = travelers, budget = budget, currency = "EUR", interests = interests.map(String::trim).filter(String::isNotBlank).distinct().take(8),
            itinerary = buildItinerary(destination.trim(), interests), createdAt = Instant.now().toString(),
        )
        trips[trip.id] = trip
        return trip
    }

    fun getTrip(id: String): TripMateTrip? = trips[id]

    fun sourcesFor(query: String): List<TripMateSource> = catalog.relevantGuides(query)

    fun searchPlaces(tripId: String, query: String, category: String? = null, maxCost: Double? = null): List<TripMatePlace> {
        val trip = trips[tripId] ?: error("Поездка не найдена.")
        return catalog.search(trip.destination, query, limit = 10)
            .filter { category.isNullOrBlank() || it.category.equals(category, ignoreCase = true) }
            .filter { maxCost == null || it.estimatedCost <= maxCost }
    }

    fun filterPlaces(tripId: String, placeIds: List<String>, maxCost: Double? = null, maxDuration: Int? = null): List<TripMatePlace> {
        val trip = trips[tripId] ?: error("Поездка не найдена.")
        return catalog.allPlaces(trip.destination).filter { place ->
            place.id in placeIds && (maxCost == null || place.estimatedCost <= maxCost) && (maxDuration == null || place.durationMinutes <= maxDuration)
        }
    }

    fun calculateBudget(tripId: String): TripMateBudget {
        val trip = trips[tripId] ?: error("Поездка не найдена.")
        val activities = trip.itinerary.sumOf { day -> day.activities.sumOf { it.estimatedCost } }
        val food = trip.itinerary.sumOf { it.activities.size } * 18.0 * trip.travelers
        val transport = trip.itinerary.size * 8.0 * trip.travelers
        return TripMateBudget(activities, food, transport, activities + food + transport, trip.currency)
    }

    fun surprise(tripId: String, variant: Int = 0, dayNumber: Int? = null, maxCost: Double? = null): TripMateSurprisePlan {
        val trip = trips[tripId] ?: error("Поездка не найдена.")
        val places = catalog.allPlaces(trip.destination)
        require(places.isNotEmpty()) { "Для этого направления пока нет каталога сюрпризов." }
        val options = listOf(
            SurpriseOption("Утро без очередей", "Медленный старт с кофе, видом и красивой прогулкой", "slow", listOf("charles-bridge", "coffee-guide", "kampa")),
            SurpriseOption("Город как кино", "Маршрут для кадров, которые захочется сохранить", "cinematic", listOf("old-town", "charles-bridge", "letna")),
            SurpriseOption("Тихая Прага", "Меньше туристов, больше воздуха и неожиданных видов", "quiet", listOf("vysehrad", "kampa", "coffee-guide")),
            SurpriseOption("Дождь — это план", "Культура, тёплая остановка и ужин без спешки", "cozy", listOf("national-gallery", "coffee-guide", "lokal")),
        )
        val option = options[Math.floorMod(variant, options.size)]
        val selected = option.placeIds.mapNotNull { id -> places.firstOrNull { it.id == id } }
            .filter { maxCost == null || it.estimatedCost <= maxCost }
            .ifEmpty { option.placeIds.mapNotNull { id -> places.firstOrNull { it.id == id } }.take(2) }
        val activities = selected.map { it.toActivity() }
        val day = dayNumber?.coerceIn(1, 14) ?: ((variant % maxOf(trip.itinerary.size, 1)) + 1)
        val totalCost = activities.sumOf { it.estimatedCost }
        val totalMinutes = activities.sumOf { it.durationMinutes }
        val budgetShare = if (trip.budget > 0) (totalCost / trip.budget * 100).coerceAtMost(100.0) else 0.0
        val interest = trip.interests.firstOrNull()?.lowercase()
        val why = if (interest != null) {
            "Подобрано для интереса «$interest»: маршрут чередует впечатление, паузу и свободное время."
        } else {
            "Маршрут чередует одно яркое место, паузу и прогулку, чтобы день не превратился в гонку."
        }
        return TripMateSurprisePlan(
            requestId = UUID.randomUUID().toString(), title = option.title, subtitle = option.subtitle, mood = option.mood,
            day = day, activities = activities, totalCost = totalCost, totalMinutes = totalMinutes, budgetShare = budgetShare,
            why = why, rainPlan = "Если начнётся дождь, оставьте ${activities.firstOrNull { it.category == "музей" }?.name ?: "первую остановку"}, а прогулку замените на кофейную паузу.", generatedAt = Instant.now().toString(),
        )
    }

    fun replaceItineraryDay(tripId: String, dayNumber: Int, title: String, placeIds: List<String>): TripMateTrip {
        val current = trips[tripId] ?: error("Поездка не найдена.")
        require(dayNumber in 1..14) { "Номер дня должен быть от 1 до 14." }
        val places = filterPlaces(tripId, placeIds)
        require(places.isNotEmpty()) { "Не найдено ни одного места для нового дня." }
        val replacement = TripMateDay(dayNumber, title.ifBlank { "Обновлённый день" }, places.map { it.toActivity() })
        val updated = current.copy(itinerary = current.itinerary.filterNot { it.day == dayNumber } + replacement).sortedItinerary()
        trips[tripId] = updated
        return updated
    }

    suspend fun chat(tripId: String, message: String): TripMateChatResponse {
        require(message.isNotBlank() && message.length <= 4_000) { "Введите сообщение длиной до 4000 символов." }
        val trip = trips[tripId] ?: error("Поездка не найдена.")
        val places = catalog.search(trip.destination, "$message ${trip.interests.joinToString(" ")}")
        val sources = catalog.relevantGuides(message)
        val context = buildString {
            append("Поездка: ${trip.destination}, ${trip.startDate} — ${trip.endDate}, ${trip.travelers} чел., бюджет ${trip.budget} ${trip.currency}.\n")
            append("Интересы: ${trip.interests.joinToString(", ").ifBlank { "не указаны" }}\n")
            append("Текущий маршрут:\n")
            trip.itinerary.forEach { day -> append("День ${day.day}: ${day.activities.joinToString { it.name }}\n") }
            append("\nНайденные места:\n")
            places.forEach { append("- ${it.name}: ${it.description} Стоимость: ${it.estimatedCost} ${trip.currency}.\n") }
            append("\nЗнания путеводителя:\n")
            sources.forEach { append("- ${it.title}: ${it.excerpt}\n") }
        }
        val instructions = "Отвечай по-русски как помощник по путешествиям TripMate. Используй только переданный контекст, не выдумывай места и цены. Если данных не хватает, задай один уточняющий вопрос. Дай практичный ответ до 180 слов."
        val modelResult = if (offline) {
            Result.failure(IllegalStateException("TRIPMATE_OFFLINE=true"))
        } else {
            runCatching { completion.complete(instructions, "Контекст:\n$context\n\nЗапрос пользователя: $message") }
        }
        val answer = modelResult.getOrElse { fallbackAnswer(message, trip, places, sources) }
        return TripMateChatResponse(UUID.randomUUID().toString(), answer, trip, sources, if (modelResult.isSuccess) "openai" else "offline-fallback", modelResult.isFailure)
    }

    private fun buildItinerary(destination: String, interests: List<String>): List<TripMateDay> {
        val places = catalog.search(destination, interests.joinToString(" ").ifBlank { "архитектура история" }, limit = 6)
        val selected = if (places.isEmpty()) catalog.allPlaces(destination).take(6) else places
        return selected.chunked(2).take(3).mapIndexed { index, items -> TripMateDay(index + 1, when (index) { 0 -> "Знакомство с городом"; 1 -> "Главные впечатления"; else -> "Спокойный финал" }, items.map { it.toActivity() }) }
    }

    private fun fallbackAnswer(message: String, trip: TripMateTrip, places: List<TripMatePlace>, sources: List<TripMateSource>): String {
        val lower = message.lowercase()
        return when {
            lower.contains("бюджет") -> "В текущем маршруте ${trip.itinerary.sumOf { day -> day.activities.sumOf { it.estimatedCost } }} ${trip.currency} ориентировочно уйдёт на места и еду. Оставьте запас на транспорт и непредвиденные расходы."
            lower.contains("дожд") -> "Для дождливого дня замените длинную прогулку на ${places.firstOrNull { it.category == "музей" }?.name ?: "музей"}, а рядом оставьте короткую остановку в помещении. ${sources.firstOrNull()?.excerpt.orEmpty()}"
            places.isNotEmpty() -> "Для вашей поездки подойдут: ${places.take(3).joinToString { it.name }}. ${places.first().description}"
            else -> "Я пока не нашёл подходящих мест в каталоге для этого запроса. Уточните город, интерес или желаемый бюджет."
        }
    }

    private fun TripMatePlace.toActivity() = TripMateActivity(id, name, category, description, durationMinutes, estimatedCost)

    private data class SurpriseOption(val title: String, val subtitle: String, val mood: String, val placeIds: List<String>)

    private fun TripMateTrip.sortedItinerary() = copy(itinerary = itinerary.sortedBy { it.day })
}

