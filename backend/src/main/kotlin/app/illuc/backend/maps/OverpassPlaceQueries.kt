package app.illuc.backend.maps

// Separate output limits keep a dense restaurant district from crowding out other activities.
// A single request leaves the second Overpass budget slot available for landmarks.
internal fun exploreAreaQuery(area: PlaceArea.Circle, filter: String): String = buildString {
    append("[out:json][timeout:8];")
    append(featuredFoodQuery(area, filter, 6))
    for (category in listOf(PlaceCategory.SIGHTS, PlaceCategory.OUTDOORS, PlaceCategory.FOOD)) {
        append("(")
        for (selector in categorySelectors(category)) {
            append("""nwr$selector["name"]$filter;""")
        }
        append(");out center tags 14;")
    }
}

internal fun featuredFoodQuery(area: PlaceArea, areaFilter: String, limit: Int): String {
    val names = localFoodNames(area).mapNotNull(OsmOverpassProvider::sanitizeOverpassRegex)
    if (names.isEmpty()) return ""
    val pattern = names.joinToString("|").replace("\\", "\\\\")
    val filters = categorySelectors(PlaceCategory.FOOD).joinToString("") { tag ->
        """nwr$tag["name"~"^($pattern)$",i]$areaFilter;"""
    }
    return "($filters);out center tags ${minOf(6, limit)};"
}

internal fun categorySelectors(category: PlaceCategory): List<String> = when (category) {
    PlaceCategory.FOOD -> listOf(
        """["amenity"~"^(restaurant|cafe|bar|pub|fast_food|bakery|ice_cream|biergarten|food_court|marketplace)$"]""",
        """["shop"="bakery"]""",
    )

    PlaceCategory.LODGING -> listOf(
        """["tourism"~"^(hotel|hostel|guest_house|motel|apartment|chalet|resort|camp_site)$"]""",
    )

    PlaceCategory.SIGHTS -> listOf(
        """["tourism"~"^(attraction|museum|gallery|viewpoint|artwork|theme_park|zoo|aquarium)$"]""",
        """["historic"~"^(monument|memorial|castle|ruins|archaeological_site|palace|cathedral|fort)$"]""",
    )

    PlaceCategory.SHOPPING -> listOf(
        """["shop"]""",
        """["amenity"="marketplace"]""",
    )

    PlaceCategory.TRANSPORT -> listOf(
        """["public_transport"~"^(station|stop_position|platform)$"]""",
        """["railway"~"^(station|halt|tram_stop|subway_entrance)$"]""",
        """["amenity"~"^(bus_station|ferry_terminal)$"]""",
        """["aeroway"="aerodrome"]""",
    )

    PlaceCategory.OUTDOORS -> listOf(
        """["leisure"~"^(park|garden|nature_reserve|playground|beach_resort)$"]""",
        """["natural"~"^(beach|peak|waterfall|wood|cliff|bay)$"]""",
    )
}
