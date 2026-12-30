import type { TripBooking, WriteBookingRequest } from "../../../api/types";
import {
  buildSnapshot,
  jsonResponse,
  type MockTripRequest,
} from "./mockTripData";

export function handleBookingsRoutes({
  state,
  url,
  method,
  body,
  nextUuid,
}: MockTripRequest): Response | undefined {
  const bookingMatch =
    /^\/api\/v1\/trips\/([^/]+)\/bookings(?:\/([^/]+))?$/.exec(url.pathname);
  if (bookingMatch) {
    const entry = state.trips.get(bookingMatch[1]!);
    if (!entry)
      return jsonResponse(
        { code: "not_found", message: "Trip not found." },
        404,
      );
    const bookingId = bookingMatch[2];
    if (method === "POST" && !bookingId) {
      const req = body as unknown as WriteBookingRequest;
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
      const created: TripBooking = {
        id: nextUuid(),
        title: req.title,
        category: req.category,
        stopIds: [...(req.stopIds ?? [])],
        provider: req.provider ?? null,
        referenceCode: req.referenceCode ?? null,
        url: req.url ?? null,
        notes: req.notes ?? null,
        start: req.start,
        end: req.end,
      };
      entry.bookings = [...(entry.bookings ?? []), created];
      entry.trip.revision += 1;
      return jsonResponse(buildSnapshot(entry), 201, {
        ETag: `"rev-${entry.trip.revision}"`,
      });
    }
    if (method === "PUT" && bookingId) {
      const req = body as unknown as WriteBookingRequest;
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
      entry.bookings = (entry.bookings ?? []).map((item) =>
        item.id === bookingId
          ? {
              ...item,
              title: req.title,
              category: req.category,
              stopIds: [...(req.stopIds ?? [])],
              provider: req.provider ?? null,
              referenceCode: req.referenceCode ?? null,
              url: req.url ?? null,
              notes: req.notes ?? null,
              start: req.start,
              end: req.end,
            }
          : item,
      );
      entry.trip.revision += 1;
      return jsonResponse(buildSnapshot(entry), 200, {
        ETag: `"rev-${entry.trip.revision}"`,
      });
    }
    if (method === "DELETE" && bookingId) {
      entry.bookings = (entry.bookings ?? []).filter(
        (item) => item.id !== bookingId,
      );
      entry.trip.revision += 1;
      return jsonResponse(buildSnapshot(entry), 200, {
        ETag: `"rev-${entry.trip.revision}"`,
      });
    }
  }

  const ticketsMatch = /^\/api\/v1\/trips\/([^/]+)\/tickets$/.exec(
    url.pathname,
  );
  if (ticketsMatch && method === "GET") {
    return jsonResponse({ tickets: [] });
  }
}
