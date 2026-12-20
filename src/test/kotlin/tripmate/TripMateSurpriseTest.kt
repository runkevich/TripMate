package tripmate

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class TripMateSurpriseTest {
    @Test
    fun `surprise plan is built from trip catalogue and rerolls`() {
        val service = TripMateService()
        val trip = service.createTrip(
            destination = "Прага",
            startDate = "2027-05-14",
            endDate = "2027-05-17",
            travelers = 2,
            budget = 600.0,
            interests = listOf("архитектура", "музеи"),
        )

        val first = service.surprise(trip.id, variant = 0)
        val second = service.surprise(trip.id, variant = 1)

        assertEquals(3, first.activities.size)
        assertTrue(first.totalMinutes > 0)
        assertTrue(first.totalCost <= trip.budget)
        assertTrue(first.why.contains("архитектура"))
        assertTrue(first.rainPlan.isNotBlank())
        assertTrue(first.title != second.title)
    }
}
