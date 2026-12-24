export const baseMaps = ["Porcelain", "Coast", "Parchment", "Lagoon", "Midnight", "Graphite"] as const;
export const iconPacks = ["Ink", "Pop", "Stamps", "Outline", "Glow"] as const;
export const densities = ["Quiet", "Balanced", "Detailed"] as const;
export const categories = ["Sights", "Food", "Nature", "Transit", "Shops", "Hotels"] as const;

export type BaseMap = typeof baseMaps[number];
export type Category = typeof categories[number];
export type IconPack = typeof iconPacks[number];
export interface MapAppearance {
  base: BaseMap;
  icons: IconPack;
  density: typeof densities[number];
  labels: boolean;
  categories: readonly Category[];
}

export const defaultMap: MapAppearance = {
  base: "Porcelain", icons: "Pop", density: "Balanced", labels: true, categories,
};

export function isDarkMap(base: BaseMap) {
  return base === "Midnight" || base === "Graphite";
}

export const mapStorageKey = "illuc.mapAppearance";

export function readMapAppearance(): MapAppearance {
  try {
    const value = JSON.parse(localStorage.getItem(mapStorageKey) ?? "{}");
    return {
      base: baseMaps.includes(value.base) ? value.base : defaultMap.base,
      icons: iconPacks.includes(value.icons) ? value.icons : defaultMap.icons,
      density: densities.includes(value.density) ? value.density : defaultMap.density,
      labels: typeof value.labels === "boolean" ? value.labels : defaultMap.labels,
      categories: Array.isArray(value.categories)
        ? categories.filter(category => value.categories.includes(category)) : categories,
    };
  } catch {
    return defaultMap;
  }
}
