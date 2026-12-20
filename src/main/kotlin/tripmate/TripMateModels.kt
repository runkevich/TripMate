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

data class TripMateToolCall(
    val name: String,
    val arguments: String,
    val result: String,
    val status: String,
)

data class TripMatePendingAction(
    val confirmationId: String,
    val toolName: String,
    val summary: String,
    val arguments: String,
)

data class TripMateAssistantResponse(
    val requestId: String,
    val answer: String,
    val trip: TripMateTrip,
    val toolCalls: List<TripMateToolCall>,
    val pendingAction: TripMatePendingAction?,
    val sources: List<TripMateSource>,
    val model: String,
    val usedFallback: Boolean,
)

data class TripMateBudget(
    val activities: Double,
    val food: Double,
    val transport: Double,
    val total: Double,
    val currency: String,
)

data class TripMateSurprisePlan(
    val requestId: String,
    val title: String,
    val subtitle: String,
    val mood: String,
    val day: Int,
    val activities: List<TripMateActivity>,
    val totalCost: Double,
    val totalMinutes: Int,
    val budgetShare: Double,
    val why: String,
    val rainPlan: String,
    val generatedAt: String,
)

