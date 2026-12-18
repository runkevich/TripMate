package tripmate

data class TripMateTrip(
    val id: String,
    val destination: String,
    val startDate: String,
    val endDate: String,
    val travelers: Int,
    val budget: Double,
    val currency: String,
    val interests: List<String>,
    val itinerary: List<TripMateDay>,
    val createdAt: String,
)

data class TripMateDay(
    val day: Int,
    val title: String,
    val activities: List<TripMateActivity>,
)

data class TripMateActivity(
    val id: String,
    val name: String,
    val category: String,
    val description: String,
    val durationMinutes: Int,
    val estimatedCost: Double,
)

data class TripMatePlace(
    val id: String,
    val destination: String,
    val name: String,
    val category: String,
    val description: String,
    val durationMinutes: Int,
    val estimatedCost: Double,
    val tags: List<String>,
)

data class TripMateSource(
    val title: String,
    val type: String,
    val excerpt: String,
)

data class TripMateChatResponse(
    val requestId: String,
    val answer: String,
    val trip: TripMateTrip,
    val sources: List<TripMateSource>,
    val model: String,
    val usedFallback: Boolean,
)

