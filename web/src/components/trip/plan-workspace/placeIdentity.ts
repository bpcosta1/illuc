import type { PinnedLocation } from "../../../api/types";
import type { MapBounds } from "../../../lib/maps";

export function isGenericPlaceName(name?: string | null): boolean {
  const normalized = (name ?? "").trim().toLowerCase();
  return (
    !normalized || normalized === "dropped pin" || normalized === "new pin"
  );
}

export function landmarkCacheKey(
  name: string,
  latitude: number,
  longitude: number,
): string {
  return `${name.trim().toLowerCase()}|${latitude.toFixed(3)},${longitude.toFixed(3)}`;
}

export function quantizeLandmarkBounds(bounds: MapBounds): {
  bounds: MapBounds;
  key: string;
} {
  const step = 0.02;
  const south = Math.max(-90, Math.floor(bounds.south / step) * step);
  const west = Math.max(-180, Math.floor(bounds.west / step) * step);
  const north = Math.min(90, Math.ceil(bounds.north / step) * step);
  const east = Math.min(180, Math.ceil(bounds.east / step) * step);
  const quantized: MapBounds = {
    west: Number(west.toFixed(4)),
    south: Number(south.toFixed(4)),
    east: Number(east.toFixed(4)),
    north: Number(north.toFixed(4)),
  };
  return {
    bounds: quantized,
    key: `${quantized.south.toFixed(2)},${quantized.west.toFixed(2)},${quantized.north.toFixed(2)},${quantized.east.toFixed(2)}`,
  };
}

export function preloadPlaceImage(url?: string) {
  if (!url || typeof Image === "undefined") return;
  try {
    const img = new Image();
    img.decoding = "async";
    img.referrerPolicy = "no-referrer";
    img.src = url;
  } catch {
    // Ignore preload failures in headless/test environments.
  }
}

export function mergeDetailedLocation(
  base: PinnedLocation,
  detail: PinnedLocation,
): PinnedLocation {
  const mergedAttribution = Array.from(
    new Set([
      ...(base.metadata?.attribution ?? []),
      ...(detail.metadata?.attribution ?? []),
    ]),
  );
  return {
    ...base,
    name: detail.name?.trim() || base.name,
    address: detail.address?.trim() || base.address,
    latitude: detail.latitude ?? base.latitude,
    longitude: detail.longitude ?? base.longitude,
    metadata: {
      ...base.metadata,
      ...detail.metadata,
      category: detail.metadata?.category ?? base.metadata?.category,
      timeZone: detail.metadata?.timeZone ?? base.metadata?.timeZone,
      source: detail.metadata?.source ?? base.metadata?.source,
      sourceId: detail.metadata?.sourceId ?? base.metadata?.sourceId,
      attribution: mergedAttribution.length ? mergedAttribution : undefined,
      enrichment: detail.metadata?.enrichment ?? base.metadata?.enrichment,
    },
  };
}
