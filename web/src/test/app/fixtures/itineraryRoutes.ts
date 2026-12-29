import type {
  CreateStopRequest,
  ItineraryStop,
  MoveStopRequest,
  ReorderDayStopsRequest,
  TripTransport,
  UpdateStopRequest,
  WriteTransportRequest,
} from "../../../api/types";
import {
  addDaysToIsoDate,
  chronologicalInsertIndex,
  diffIsoDays,
} from "../../../lib/dates";
import {
  buildSnapshot,
  jsonResponse,
  type MockTripRequest,
} from "./mockTripData";

export function handleItineraryRoutes({
  state,
  url,
  method,
  body,
  nextUuid,
}: MockTripRequest): Response | undefined {
  const transportMatch = /^\/api\/v1\/trips\/([^/]+)\/transports$/.exec(
    url.pathname,
  );
  if (transportMatch && method === "POST") {
    const entry = state.trips.get(transportMatch[1]!);
    if (!entry)
      return jsonResponse(
        { code: "not_found", message: "Trip not found." },
        404,
      );
    const req = body as unknown as WriteTransportRequest;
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
    const transport: TripTransport = {
      id: nextUuid(),
      tripId: entry.trip.id,
      title: req.title,
      mode: req.mode,
      showOnItinerary: req.showOnItinerary ?? true,
      notes: req.notes,
      segments: req.segments.map((segment, position) => ({
        ...segment,
        id: nextUuid(),
        position,
      })),
      createdAt: entry.trip.createdAt,
      updatedAt: entry.trip.updatedAt,
    };
    entry.transports = [...(entry.transports ?? []), transport];
    entry.trip.revision += 1;
    return jsonResponse({ transport, snapshot: buildSnapshot(entry) }, 201);
  }

  const createStopMatch = /^\/api\/v1\/trips\/([^/]+)\/stops$/.exec(
    url.pathname,
  );
  if (createStopMatch && method === "POST") {
    const entry = state.trips.get(createStopMatch[1]!);
    if (!entry)
      return jsonResponse(
        { code: "not_found", message: "Trip not found." },
        404,
      );
    const req = body as unknown as CreateStopRequest;
    if (req.expectedRevision !== entry.trip.revision) {
      return jsonResponse(
        {
          code: "stale_revision",
          message: `Trip was modified since revision ${req.expectedRevision} (current revision is ${entry.trip.revision}).`,
          expectedRevision: req.expectedRevision,
          currentRevision: entry.trip.revision,
        },
        409,
      );
    }
    const sameDay = entry.stops
      .filter((s) => s.dayDate === req.dayDate)
      .sort((a, b) => a.position - b.position);
    const insertAt =
      req.position ??
      (req.start
        ? chronologicalInsertIndex(sameDay, req.start)
        : sameDay.length);
    const stop: ItineraryStop = {
      id: nextUuid(),
      tripId: entry.trip.id,
      dayDate: req.dayDate,
      position: insertAt,
      category: req.category,
      title: req.title,
      savedPlaceId: req.savedPlaceId ?? null,
      start: req.start ?? null,
      end: req.end ?? null,
      location: req.location ?? null,
      arrivalLocation: req.arrivalLocation ?? null,
      notes: req.notes ?? null,
      bookings: (req.bookings ?? []).map((b) => ({
        id: b.id ?? nextUuid(),
        provider: b.provider ?? null,
        referenceCode: b.referenceCode,
        url: b.url ?? null,
        notes: b.notes ?? null,
      })),
      createdAt: "2026-10-01T12:00:00Z",
      updatedAt: "2026-10-01T12:00:00Z",
    };
    for (const draft of req.bookingChanges?.create ?? []) {
      const id = nextUuid();
      const bookingCategory =
        stop.category === "lodging"
          ? "stay"
          : stop.category === "flight" || stop.category === "transit"
            ? "transport"
            : stop.category;
      entry.bookings = [
        ...(entry.bookings ?? []),
        {
          ...draft,
          id,
          title: stop.title,
          category: bookingCategory,
          stopIds: [stop.id],
          start: stop.start ?? undefined,
          end: stop.end ?? undefined,
        },
      ];
      if (draft.referenceCode)
        stop.bookings.push({
          ...draft,
          id,
          referenceCode: draft.referenceCode,
        });
    }
    sameDay.splice(insertAt, 0, stop);
    sameDay.forEach((row, pos) => {
      row.position = pos;
    });
    entry.stops.push(stop);
    entry.trip.revision += 1;
    return jsonResponse({ stop, snapshot: buildSnapshot(entry) }, 201, {
      ETag: `"rev-${entry.trip.revision}"`,
    });
  }

  const reorderMatch = /^\/api\/v1\/trips\/([^/]+)\/stops\/reorder$/.exec(
    url.pathname,
  );
  if (reorderMatch && method === "POST") {
    const entry = state.trips.get(reorderMatch[1]!);
    if (!entry)
      return jsonResponse(
        { code: "not_found", message: "Trip not found." },
        404,
      );
    const req = body as unknown as ReorderDayStopsRequest;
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
    req.stopIds.forEach((id, pos) => {
      const stop = entry.stops.find((s) => s.id === id);
      if (stop) stop.position = pos;
    });
    entry.trip.revision += 1;
    return jsonResponse(buildSnapshot(entry), 200, {
      ETag: `"rev-${entry.trip.revision}"`,
    });
  }

  const moveMatch = /^\/api\/v1\/trips\/([^/]+)\/stops\/([^/]+)\/move$/.exec(
    url.pathname,
  );
  if (moveMatch && method === "POST") {
    const entry = state.trips.get(moveMatch[1]!);
    if (!entry)
      return jsonResponse(
        { code: "not_found", message: "Trip not found." },
        404,
      );
    const stop = entry.stops.find((s) => s.id === moveMatch[2]);
    if (!stop)
      return jsonResponse(
        { code: "not_found", message: "Stop not found." },
        404,
      );
    const req = body as unknown as MoveStopRequest;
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
    const sourceDay = stop.dayDate;
    const deltaDays = diffIsoDays(sourceDay, req.targetDayDate) ?? 0;
    stop.dayDate = req.targetDayDate;
    if (req.clearTimes) {
      stop.start = null;
      stop.end = null;
    } else if (deltaDays !== 0) {
      if (stop.start) {
        stop.start = {
          ...stop.start,
          date: addDaysToIsoDate(stop.start.date, deltaDays) ?? stop.start.date,
        };
      }
      if (stop.end) {
        stop.end = {
          ...stop.end,
          date: addDaysToIsoDate(stop.end.date, deltaDays) ?? stop.end.date,
        };
      }
    }
    const targetOthers = entry.stops
      .filter((s) => s.dayDate === req.targetDayDate && s.id !== stop.id)
      .sort((a, b) => a.position - b.position);
    const insertAt = req.targetPosition ?? targetOthers.length;
    targetOthers.splice(insertAt, 0, stop);
    targetOthers.forEach((s, idx) => {
      s.position = idx;
    });
    if (sourceDay !== req.targetDayDate) {
      entry.stops
        .filter((s) => s.dayDate === sourceDay)
        .sort((a, b) => a.position - b.position)
        .forEach((s, idx) => {
          s.position = idx;
        });
    }
    entry.trip.revision += 1;
    return jsonResponse(buildSnapshot(entry), 200, {
      ETag: `"rev-${entry.trip.revision}"`,
    });
  }

  const stopMatch = /^\/api\/v1\/trips\/([^/]+)\/stops\/([^/]+)$/.exec(
    url.pathname,
  );
  if (stopMatch) {
    const entry = state.trips.get(stopMatch[1]!);
    if (!entry)
      return jsonResponse(
        { code: "not_found", message: "Trip not found." },
        404,
      );
    const stopIndex = entry.stops.findIndex((s) => s.id === stopMatch[2]);
    if (stopIndex === -1) {
      return jsonResponse(
        { code: "not_found", message: "Stop not found." },
        404,
      );
    }

    if (method === "PATCH") {
      const req = body as unknown as UpdateStopRequest;
      if (req.expectedRevision !== entry.trip.revision) {
        return jsonResponse(
          {
            code: "stale_revision",
            message: `Trip was modified since revision ${req.expectedRevision} (current revision is ${entry.trip.revision}).`,
            expectedRevision: req.expectedRevision,
            currentRevision: entry.trip.revision,
          },
          409,
        );
      }
      const existing = entry.stops[stopIndex]!;
      const updated: ItineraryStop = {
        ...existing,
        dayDate: req.dayDate ?? existing.dayDate,
        category: req.category ?? existing.category,
        title: req.title ?? existing.title,
        start: req.start !== undefined ? req.start : existing.start,
        end: req.end !== undefined ? req.end : existing.end,
        location: req.location !== undefined ? req.location : existing.location,
        arrivalLocation:
          req.arrivalLocation !== undefined
            ? req.arrivalLocation
            : existing.arrivalLocation,
        notes: req.notes !== undefined ? req.notes : existing.notes,
        bookings:
          req.bookings !== undefined
            ? req.bookings.map((b) => ({
                id: b.id ?? nextUuid(),
                provider: b.provider ?? null,
                referenceCode: b.referenceCode,
                url: b.url ?? null,
                notes: b.notes ?? null,
              }))
            : existing.bookings,
        updatedAt: "2026-10-01T14:00:00Z",
      };
      entry.stops[stopIndex] = updated;
      if (req.position !== undefined || updated.dayDate !== existing.dayDate) {
        for (const date of new Set([existing.dayDate, updated.dayDate])) {
          const rows = entry.stops
            .filter((item) => item.dayDate === date && item !== updated)
            .sort((a, b) => a.position - b.position);
          if (date === updated.dayDate)
            rows.splice(req.position ?? rows.length, 0, updated);
          rows.forEach((row, position) => {
            row.position = position;
          });
        }
      }
      entry.trip.revision += 1;
      return jsonResponse(
        { stop: updated, snapshot: buildSnapshot(entry) },
        200,
        {
          ETag: `"rev-${entry.trip.revision}"`,
        },
      );
    }

    if (method === "DELETE") {
      const expected = Number(url.searchParams.get("expectedRevision"));
      if (expected !== entry.trip.revision) {
        return jsonResponse(
          {
            code: "stale_revision",
            message: "Stale revision.",
            expectedRevision: expected,
            currentRevision: entry.trip.revision,
          },
          409,
        );
      }
      const [removed] = entry.stops.splice(stopIndex, 1);
      if (removed) {
        entry.stops
          .filter((s) => s.dayDate === removed.dayDate)
          .sort((a, b) => a.position - b.position)
          .forEach((s, idx) => {
            s.position = idx;
          });
      }
      entry.trip.revision += 1;
      return jsonResponse(buildSnapshot(entry), 200, {
        ETag: `"rev-${entry.trip.revision}"`,
      });
    }
  }
}
