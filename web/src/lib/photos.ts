import type { TripSummary } from "../api/types";
import beach from "@assets/photos/drawable-nodpi/travel_beach.webp";
import hills from "@assets/photos/drawable-nodpi/travel_hills.webp";
import trail from "@assets/photos/drawable-nodpi/travel_trail.webp";
import kyoto from "@assets/photos/drawable-nodpi/travel_kyoto.webp";
import porto from "@assets/photos/drawable-nodpi/travel_porto.webp";
import dolomites from "@assets/photos/drawable-nodpi/travel_dolomites.webp";

// Decorative trip covers stay stable across renames and work without a photo service.
function landscape(id: string) {
  let hash = 0;
  for (let i = 0; i < id.length; i++) hash = (31 * hash + id.charCodeAt(i)) | 0;
  return [beach, hills, trail][(hash >>> 0) % 3]!;
}

export function tripPhoto(trip: Pick<TripSummary, "id" | "destination" | "title">) {
  const name = trip.destination?.name || trip.title;
  if (/\bporto\b/i.test(name)) return porto;
  if (/\bkyoto\b/i.test(name)) return kyoto;
  if (/\bdolomit(es|i)\b/i.test(name)) return dolomites;
  return landscape(trip.id);
}
