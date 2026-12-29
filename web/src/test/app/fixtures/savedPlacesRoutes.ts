import type {
  ItineraryStop,
  PinnedLocation,
  PlaceCollection,
  SavedPlace,
  WriteCollectionRequest,
  WriteDayRequest,
} from "../../../api/types";
import {
  buildSnapshot,
  jsonResponse,
  type MockTripRequest,
} from "./mockTripData";

export function handleSavedPlacesRoutes({
  state,
  url,
  method,
  body,
  nextUuid,
}: MockTripRequest): Response | undefined {
  const savedPlacesAddMatch =
    /^\/api\/v1\/trips\/([^/]+)\/saved-places\/([^/]+)\/add-to-itinerary$/.exec(
      url.pathname,
    );
  if (savedPlacesAddMatch && method === "POST") {
    const entry = state.trips.get(savedPlacesAddMatch[1]!);
    if (!entry)
      return jsonResponse(
        { code: "not_found", message: "Trip not found." },
        404,
      );
    const place = (entry.savedPlaces ?? []).find(
      (item) => item.id === savedPlacesAddMatch[2],
    );
    if (!place)
      return jsonResponse(
        { code: "not_found", message: "Saved place not found." },
        404,
      );
    const dayDate = String(body?.dayDate ?? "");
    const sameDay = entry.stops.filter((s) => s.dayDate === dayDate);
    const stop: ItineraryStop = {
      id: nextUuid(),
      tripId: entry.trip.id,
      dayDate,
      position: sameDay.length,
      category: "activity",
      title: place.location.name,
      savedPlaceId: place.id,
      location: place.location,
      notes: body?.copyNotes ? (place.notes ?? null) : null,
      bookings: [],
      createdAt: "2026-10-01T12:00:00Z",
      updatedAt: "2026-10-01T12:00:00Z",
    };
    entry.stops.push(stop);
    entry.trip.revision += 1;
    return jsonResponse({ stop, snapshot: buildSnapshot(entry) }, 201, {
      ETag: `"rev-${entry.trip.revision}"`,
    });
  }

  const savedPlaceMatch =
    /^\/api\/v1\/trips\/([^/]+)\/saved-places(?:\/([^/]+))?$/.exec(
      url.pathname,
    );
  if (savedPlaceMatch) {
    const entry = state.trips.get(savedPlaceMatch[1]!);
    if (!entry)
      return jsonResponse(
        { code: "not_found", message: "Trip not found." },
        404,
      );
    const placeId = savedPlaceMatch[2];
    if ((method === "POST" && !placeId) || (method === "PUT" && placeId)) {
      const savedPlace: SavedPlace = {
        id: placeId ?? nextUuid(),
        tripId: entry.trip.id,
        location: body?.location as PinnedLocation,
        notes: (body?.notes as string | undefined) ?? undefined,
        createdAt: "2026-10-01T12:00:00Z",
        updatedAt: "2026-10-01T12:00:00Z",
      };
      const existing = entry.savedPlaces ?? [];
      entry.savedPlaces = placeId
        ? existing.map((item) => (item.id === placeId ? savedPlace : item))
        : [...existing, savedPlace];
      entry.trip.revision += 1;
      return jsonResponse(
        { savedPlace, snapshot: buildSnapshot(entry) },
        placeId ? 200 : 201,
        {
          ETag: `"rev-${entry.trip.revision}"`,
        },
      );
    }
    if (method === "DELETE" && placeId) {
      entry.savedPlaces = (entry.savedPlaces ?? []).filter(
        (item) => item.id !== placeId,
      );
      entry.trip.revision += 1;
      return jsonResponse(buildSnapshot(entry), 200, {
        ETag: `"rev-${entry.trip.revision}"`,
      });
    }
  }

  const dayMetaMatch = /^\/api\/v1\/trips\/([^/]+)\/days\/([^/]+)$/.exec(
    url.pathname,
  );
  if (dayMetaMatch && method === "PUT") {
    const entry = state.trips.get(dayMetaMatch[1]!);
    if (!entry)
      return jsonResponse(
        { code: "not_found", message: "Trip not found." },
        404,
      );
    const req = body as unknown as WriteDayRequest;
    if (req.expectedRevision !== entry.trip.revision) {
      return jsonResponse(
        {
          code: "stale_revision",
          message: "Stale revision.",
          expectedRevision: req.expectedRevision,
          currentRevision: entry.trip.revision,
        },
        409,
      );
    }
    if (!entry.dayMeta) entry.dayMeta = new Map();
    const date = decodeURIComponent(dayMetaMatch[2]!);
    if (!req.title && !req.notes) {
      entry.dayMeta.delete(date);
    } else {
      entry.dayMeta.set(date, {
        title: req.title ?? null,
        notes: req.notes ?? null,
      });
    }
    entry.trip.revision += 1;
    return jsonResponse(buildSnapshot(entry), 200, {
      ETag: `"rev-${entry.trip.revision}"`,
    });
  }

  const collectionMatch =
    /^\/api\/v1\/trips\/([^/]+)\/collections(?:\/([^/]+))?$/.exec(url.pathname);
  if (collectionMatch) {
    const entry = state.trips.get(collectionMatch[1]!);
    if (!entry)
      return jsonResponse(
        { code: "not_found", message: "Trip not found." },
        404,
      );
    const colId = collectionMatch[2];
    if (method === "POST" && !colId) {
      const req = body as unknown as WriteCollectionRequest;
      if (req.expectedRevision !== entry.trip.revision) {
        return jsonResponse(
          {
            code: "stale_revision",
            message: "Stale revision.",
            currentRevision: entry.trip.revision,
          },
          409,
        );
      }
      const created: PlaceCollection = {
        id: nextUuid(),
        name: req.name,
        placeIds: [...(req.placeIds ?? [])],
      };
      entry.collections = [...(entry.collections ?? []), created];
      entry.trip.revision += 1;
      return jsonResponse(buildSnapshot(entry), 201, {
        ETag: `"rev-${entry.trip.revision}"`,
      });
    }
    if (method === "PUT" && colId) {
      const req = body as unknown as WriteCollectionRequest;
      if (req.expectedRevision !== entry.trip.revision) {
        return jsonResponse(
          {
            code: "stale_revision",
            message: "Stale revision.",
            currentRevision: entry.trip.revision,
          },
          409,
        );
      }
      entry.collections = (entry.collections ?? []).map((col) =>
        col.id === colId
          ? {
              ...col,
              name: req.name,
              placeIds: [...(req.placeIds ?? col.placeIds)],
            }
          : col,
      );
      entry.trip.revision += 1;
      return jsonResponse(buildSnapshot(entry), 200, {
        ETag: `"rev-${entry.trip.revision}"`,
      });
    }
    if (method === "DELETE" && colId) {
      entry.collections = (entry.collections ?? []).filter(
        (col) => col.id !== colId,
      );
      entry.trip.revision += 1;
      return jsonResponse(buildSnapshot(entry), 200, {
        ETag: `"rev-${entry.trip.revision}"`,
      });
    }
  }
}
