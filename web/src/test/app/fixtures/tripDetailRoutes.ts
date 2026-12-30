import type { TripWeatherResponse, UpdateTripRequest } from "../../../api/types";
import {
  addDaysToIsoDate,
  diffIsoDays,
  isFixedScheduleStop,
} from "../../../lib/dates";
import {
  buildSnapshot,
  jsonResponse,
  type MockTripRequest,
} from "./mockTripData";

export function handleTripDetailRoutes({
  state,
  url,
  method,
  headers,
  body,
}: MockTripRequest): Response | undefined {
  const weatherMatch = /^\/api\/v1\/trips\/([^/]+)\/weather$/.exec(url.pathname);
  if (weatherMatch && method === "GET") {
    const tripId = weatherMatch[1]!;
    const entry = state.trips.get(tripId);
    if (!entry) {
      return jsonResponse(
        { code: "not_found", message: "Trip not found." },
        404,
      );
    }
    if (state.weatherResponse) {
      return state.weatherResponse(tripId, entry);
    }
    if (entry.weather) {
      const payload =
        typeof entry.weather === "function" ? entry.weather(entry) : entry.weather;
      return jsonResponse(payload);
    }
    return jsonResponse({
      tripId,
      days: [],
      fetchedAt: new Date().toISOString(),
      attribution: [],
    } satisfies TripWeatherResponse);
  }

  const tripMatch = /^\/api\/v1\/trips\/([^/]+)$/.exec(url.pathname);
  if (tripMatch) {
    const tripId = tripMatch[1]!;
    const entry = state.trips.get(tripId);
    if (!entry) {
      return jsonResponse(
        { code: "not_found", message: "Trip not found." },
        404,
      );
    }

    if (method === "GET") {
      const etag = `"rev-${entry.trip.revision}"`;
      if (headers.get("If-None-Match") === etag) {
        return new Response(null, { status: 304, headers: { ETag: etag } });
      }
      return jsonResponse(buildSnapshot(entry), 200, { ETag: etag });
    }

    if (method === "PATCH") {
      const req = body as unknown as UpdateTripRequest;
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
      const prevStartDate = entry.trip.startDate;
      const nextStartDate =
        req.startDate !== undefined ? req.startDate : entry.trip.startDate;
      const delta =
        req.shiftFlexibleDays && prevStartDate && nextStartDate
          ? diffIsoDays(prevStartDate, nextStartDate)
          : null;
      if (delta && delta !== 0) {
        const linkedBookingStopIds = new Set<string>();
        for (const bk of entry.bookings ?? []) {
          for (const sid of bk.stopIds) linkedBookingStopIds.add(sid);
        }
        for (const stop of entry.stops) {
          if (isFixedScheduleStop(stop, linkedBookingStopIds)) continue;
          stop.dayDate = addDaysToIsoDate(stop.dayDate, delta) ?? stop.dayDate;
          if (stop.start) {
            stop.start = {
              ...stop.start,
              date: addDaysToIsoDate(stop.start.date, delta) ?? stop.start.date,
            };
          }
          if (stop.end) {
            stop.end = {
              ...stop.end,
              date: addDaysToIsoDate(stop.end.date, delta) ?? stop.end.date,
            };
          }
        }
      }
      entry.trip = {
        ...entry.trip,
        title: req.title ?? entry.trip.title,
        description:
          req.description !== undefined
            ? req.description
            : entry.trip.description,
        startDate: nextStartDate,
        endDate: req.endDate !== undefined ? req.endDate : entry.trip.endDate,
        homeTimeZone:
          req.homeTimeZone !== undefined
            ? req.homeTimeZone
            : entry.trip.homeTimeZone,
        revision: entry.trip.revision + 1,
        updatedAt: "2026-10-01T13:00:00Z",
      };
      return jsonResponse(buildSnapshot(entry), 200, {
        ETag: `"rev-${entry.trip.revision}"`,
      });
    }

    if (method === "DELETE") {
      const expected = Number(url.searchParams.get("expectedRevision"));
      if (expected !== entry.trip.revision) {
        return jsonResponse(
          {
            code: "stale_revision",
            message: "Trip revision mismatch.",
            expectedRevision: expected,
            currentRevision: entry.trip.revision,
          },
          409,
        );
      }
      state.trips.delete(tripId);
      return new Response(null, { status: 204 });
    }
  }
}
