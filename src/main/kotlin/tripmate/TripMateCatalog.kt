package tripmate

/** Small deterministic catalogue for the first vertical slice. It keeps the demo usable offline. */
class TripMateCatalog {
    private val places = listOf(
        TripMatePlace("old-town", "Прага", "Старый город и Астрономические часы", "архитектура", "Исторический центр с площадью, ратушей и готическими фасадами.", 120, 0.0, listOf("архитектура", "история", "центр")),
        TripMatePlace("charles-bridge", "Прага", "Карлов мост на рассвете", "архитектура", "Пешеходный мост с видами на Влтаву и Пражский град.", 75, 0.0, listOf("архитектура", "прогулка", "фото")),
        TripMatePlace("prague-castle", "Прага", "Пражский град и собор Святого Вита", "история", "Большой исторический комплекс на холме с панорамой города.", 180, 18.0, listOf("архитектура", "история", "панорама")),
        TripMatePlace("national-gallery", "Прага", "Национальная галерея", "музей", "Коллекция искусства в помещении — хороший вариант для дождливого дня.", 150, 12.0, listOf("музей", "искусство", "дождь")),
        TripMatePlace("kampa", "Прага", "Парк Кампа и остров", "парк", "Спокойная прогулка у воды рядом с Малой Страной.", 90, 0.0, listOf("парк", "прогулка", "вода")),
        TripMatePlace("lokal", "Прага", "Lokál — чешская кухня", "еда", "Неформальное место с классическими чешскими блюдами.", 90, 22.0, listOf("еда", "ужин", "чешская кухня")),
        TripMatePlace("vysehrad", "Прага", "Вышеград", "история", "Крепость, парк и вид на город вдали от самого загруженного центра.", 150, 0.0, listOf("архитектура", "история", "парк")),
        TripMatePlace("kutna-hora", "Прага", "Кутна-Гора", "за городом", "Однодневная поездка с костёлом Всех Святых и историческим центром.", 480, 28.0, listOf("за городом", "история", "один день")),
        TripMatePlace("letna", "Прага", "Парк Летна", "парк", "Большой парк с видом на мосты и Влтаву.", 100, 0.0, listOf("парк", "панорама", "прогулка")),
        TripMatePlace("coffee-guide", "Прага", "Кофейная остановка в центре", "еда", "Небольшая пауза между прогулками, чтобы не перегружать день.", 45, 8.0, listOf("еда", "кофе", "пауза")),
    )

    private val guides = listOf(
        TripMateSource("Путеводитель TripMate: ритм поездки", "guide", "На день лучше планировать два крупных места и одну гибкую остановку, оставляя запас времени на дорогу."),
        TripMateSource("Путеводитель TripMate: бюджет", "guide", "Ориентировочный бюджет маршрута складывается из стоимости входных билетов, еды и междугородной поездки."),
        TripMateSource("Путеводитель TripMate: дождливый день", "guide", "В дождь заменяйте длинные прогулки на музеи и места в помещении, сохраняя одну короткую прогулку рядом."),
    )

    fun allPlaces(destination: String): List<TripMatePlace> = places.filter { it.destination.equals(destination, ignoreCase = true) }

    fun search(destination: String, query: String, limit: Int = 6): List<TripMatePlace> {
        val tokens = query.lowercase().split(Regex("[^\\p{L}\\p{N}]+"))
            .filter { it.length > 2 }
        return allPlaces(destination).sortedByDescending { place ->
            tokens.count { token -> place.name.lowercase().contains(token) || place.description.lowercase().contains(token) || place.tags.any { tag -> tag.contains(token) } }
        }.take(limit)
    }

    fun relevantGuides(query: String, limit: Int = 2): List<TripMateSource> {
        val tokens = query.lowercase().split(Regex("[^\\p{L}\\p{N}]+"))
            .filter { it.length > 3 }
        return guides.sortedByDescending { guide -> tokens.count { token -> guide.title.lowercase().contains(token) || guide.excerpt.lowercase().contains(token) } }.take(limit)
    }
}

