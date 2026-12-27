export type DirectionsProvider = "google" | "apple" | "osm" | "waze";

export const DIRECTIONS_STORAGE_KEY = "illuc.directionsProvider";

export const DIRECTIONS_PROVIDERS: ReadonlyArray<{
  id: DirectionsProvider;
  label: string;
  description: string;
}> = [
  {
    id: "google",
    label: "Google Maps",
    description: "Default directions provider on this device.",
  },
  {
    id: "apple",
    label: "Apple Maps",
    description: "Opens in Apple Maps on macOS and iOS.",
  },
  {
    id: "osm",
    label: "OpenStreetMap",
    description: "Web directions via openstreetmap.org.",
  },
  {
    id: "waze",
    label: "Waze",
    description: "Turn-by-turn navigation in Waze.",
  },
];

export function isDirectionsProvider(value: unknown): value is DirectionsProvider {
  return value === "google" || value === "apple" || value === "osm" || value === "waze";
}

export function readDirectionsProvider(): DirectionsProvider {
  if (typeof window === "undefined") return "google";
  try {
    const raw = window.localStorage.getItem(DIRECTIONS_STORAGE_KEY);
    if (isDirectionsProvider(raw)) return raw;
  } catch {
    // Ignore storage read errors in restricted environments.
  }
  return "google";
}

export function writeDirectionsProvider(provider: DirectionsProvider): void {
  if (typeof window === "undefined") return;
  try {
    window.localStorage.setItem(DIRECTIONS_STORAGE_KEY, provider);
  } catch {
    // Ignore storage write errors in restricted environments.
  }
}

export function directionsProviderLabel(provider: DirectionsProvider): string {
  return DIRECTIONS_PROVIDERS.find((item) => item.id === provider)?.label ?? "Google Maps";
}
