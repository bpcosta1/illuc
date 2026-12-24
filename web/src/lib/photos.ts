import type { ItineraryStop, PinnedLocation, SavedPlace, TripSummary } from "../api/types";
import beach from "@assets/photos/drawable-nodpi/travel_beach.webp";
import hills from "@assets/photos/drawable-nodpi/travel_hills.webp";
import trail from "@assets/photos/drawable-nodpi/travel_trail.webp";
import kyoto from "@assets/photos/drawable-nodpi/travel_kyoto.webp";
import porto from "@assets/photos/drawable-nodpi/travel_porto.webp";
import dolomites from "@assets/photos/drawable-nodpi/travel_dolomites.webp";
import station from "@assets/photos/drawable-nodpi/travel_station.webp";
import cathedral from "@assets/photos/drawable-nodpi/travel_cathedral.webp";
import ribeira from "@assets/photos/drawable-nodpi/travel_ribeira.webp";
import flight from "@assets/photos/drawable-nodpi/travel_flight.webp";
import hotel from "@assets/photos/drawable-nodpi/travel_hotel.webp";
import cafe from "@assets/photos/drawable-nodpi/travel_cafe.webp";
import { resolvePoiVisual } from "./mapPoi";

// Decorative covers stay stable across renames and work without a photo service.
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

export function stopPhoto(stop: ItineraryStop) {
  const name = stop.location?.name || stop.title;
  if (/s[ãa]o bento/i.test(name)) return station;
  if (/porto cathedral|sé do porto/i.test(name)) return cathedral;
  if (/ribeira/i.test(name)) return ribeira;
  switch (stop.category) {
    case "flight": return flight;
    case "food": return cafe;
    case "lodging": return hotel;
    default: return landscape(stop.id);
  }
}

export function placePhoto(placeOrLocation: SavedPlace | PinnedLocation) {
  const location = "location" in placeOrLocation ? placeOrLocation.location : placeOrLocation;
  const seed = "id" in placeOrLocation ? placeOrLocation.id : `${location.name}:${location.latitude.toFixed(4)}:${location.longitude.toFixed(4)}`;
  const name = location.name;
  if (/s[ãa]o bento/i.test(name)) return station;
  if (/cathedral|s[ée] do porto|church|basilica/i.test(name)) return cathedral;
  if (/ribeira|old town|market square/i.test(name)) return ribeira;
  const visual = resolvePoiVisual(location.metadata?.category);
  switch (visual.group) {
    case "Food": return cafe;
    case "Hotels": return hotel;
    case "Transit": return visual.symbol === "plane" ? flight : station;
    case "Nature": return trail;
    case "Sights": return visual.symbol === "church" ? cathedral : ribeira;
    default: return landscape(seed);
  }
}
