package app.illuc.android.data.model

import kotlinx.serialization.Serializable

enum class BaseMap {
    Porcelain, Coast, Parchment, Lagoon, Midnight, Graphite;

    val isDark: Boolean get() = this == Midnight || this == Graphite
}

enum class PoiIconPack { Ink, Pop, Stamps, Outline, Glow }
enum class PoiDensity(val minimumZoom: Int, val padding: Int) {
    Quiet(14, 40), Balanced(13, 20), Detailed(12, 7),
}
enum class PoiCategory { Sights, Food, Nature, Transit, Shops, Hotels }

@Serializable
data class MapAppearance(
    val base: BaseMap = BaseMap.Porcelain,
    val icons: PoiIconPack = PoiIconPack.Pop,
    val density: PoiDensity = PoiDensity.Balanced,
    val labels: Boolean = true,
    val categories: Set<PoiCategory> = PoiCategory.entries.toSet(),
)
