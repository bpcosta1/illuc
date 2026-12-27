import type {
  BookingReferenceInput,
  CreateStopRequest,
  CreateTripRequest,
  FieldError,
  ItineraryStop,
  LocalMoment,
  Location,
  PinnedLocation,
  StopCategory,
  Trip,
  UpdateStopRequest,
  UpdateTripRequest,
} from "../api/types";
import { compareLocalMoments, isValidIanaTimeZone, parseIsoDateParts } from "./dates";

export interface TripDraft {
  title: string;
  description: string;
  startDate: string;
  endDate: string;
  homeTimeZone: string;
  destination?: PinnedLocation | null;
}

export interface BookingDraft {
  clientKey: string;
  id: string | null;
  provider: string;
  referenceCode: string;
  url: string;
  notes: string;
}

export interface LocationDraft {
  name: string;
  address: string;
  latitude: string;
  longitude: string;
  metadata?: Location["metadata"];
}

export interface MomentDraft {
  enabled: boolean;
  date: string;
  time: string;
  timeZone: string;
}

export interface StopDraft {
  dayDate: string;
  category: StopCategory;
  title: string;
  savedPlaceId: string | null;
  start: MomentDraft;
  end: MomentDraft;
  durationMinutes: string;
  location: LocationDraft;
  arrivalLocation: LocationDraft;
  notes: string;
  bookings: BookingDraft[];
}

let bookingKeyCounter = 0;

export function nextBookingClientKey(): string {
  bookingKeyCounter += 1;
  return `booking-${bookingKeyCounter}`;
}

export function createEmptyTripDraft(defaultTimeZone = ""): TripDraft {
  return {
    title: "",
    description: "",
    startDate: "",
    endDate: "",
    homeTimeZone: defaultTimeZone,
  };
}

export function tripToDraft(trip: Trip): TripDraft {
  return {
    title: trip.title,
    description: trip.description ?? "",
    startDate: trip.startDate ?? "",
    endDate: trip.endDate ?? "",
    homeTimeZone: trip.homeTimeZone ?? "",
  };
}

export function validateTripDraft(draft: TripDraft): FieldError[] {
  const errors: FieldError[] = [];
  const title = draft.title.trim();
  if (!title) {
    errors.push({ field: "title", message: "Enter a trip name." });
  } else if (title.length > 200) {
    errors.push({ field: "title", message: "Keep the trip name under 200 characters." });
  }

  if (draft.description.trim().length > 4000) {
    errors.push({ field: "description", message: "Keep the description under 4000 characters." });
  }

  for (const field of ["startDate", "endDate"] as const) {
    if (draft[field] && !parseIsoDateParts(draft[field])) {
      errors.push({ field, message: "Enter a valid date as YYYY-MM-DD." });
    }
  }
  if (draft.startDate && draft.endDate && draft.endDate < draft.startDate) {
    errors.push({ field: "endDate", message: "End date must not be earlier than start date." });
  }

  const tz = draft.homeTimeZone.trim();
  if (tz && !isValidIanaTimeZone(tz)) {
    errors.push({
      field: "homeTimeZone",
      message: "Choose a valid time zone from the list (for example, Warsaw, Poland).",
    });
  }

  return errors;
}

export function draftToCreateTripRequest(draft: TripDraft): CreateTripRequest {
  return {
    title: draft.title.trim(),
    description: draft.description.trim() ? draft.description.trim() : null,
    startDate: draft.startDate.trim() ? draft.startDate.trim() : null,
    endDate: draft.endDate.trim() ? draft.endDate.trim() : null,
    homeTimeZone: draft.homeTimeZone.trim() ? draft.homeTimeZone.trim() : null,
    ...(draft.destination !== undefined && { destination: draft.destination }),
  };
}

export function draftToUpdateTripRequest(
  draft: TripDraft,
  expectedRevision: number,
  options?: { shiftFlexibleDays?: boolean },
): UpdateTripRequest {
  return {
    expectedRevision,
    title: draft.title.trim(),
    description: draft.description.trim() ? draft.description.trim() : null,
    startDate: draft.startDate.trim() ? draft.startDate.trim() : null,
    endDate: draft.endDate.trim() ? draft.endDate.trim() : null,
    homeTimeZone: draft.homeTimeZone.trim() ? draft.homeTimeZone.trim() : null,
    ...(draft.destination !== undefined && { destination: draft.destination }),
    ...(options?.shiftFlexibleDays !== undefined && { shiftFlexibleDays: options.shiftFlexibleDays }),
  };
}

export function createEmptyBookingDraft(): BookingDraft {
  return {
    clientKey: nextBookingClientKey(),
    id: null,
    provider: "",
    referenceCode: "",
    url: "",
    notes: "",
  };
}

export function createEmptyLocationDraft(): LocationDraft {
  return {
    name: "",
    address: "",
    latitude: "",
    longitude: "",
  };
}

export function createEmptyStopDraft(dayDate: string, defaultTimeZone = ""): StopDraft {
  return {
    dayDate,
    category: "activity",
    title: "",
    savedPlaceId: null,
    start: {
      enabled: false,
      date: dayDate,
      time: "09:00",
      timeZone: defaultTimeZone,
    },
    end: {
      enabled: false,
      date: dayDate,
      time: "10:30",
      timeZone: defaultTimeZone,
    },
    durationMinutes: "",
    location: createEmptyLocationDraft(),
    arrivalLocation: createEmptyLocationDraft(),
    notes: "",
    bookings: [],
  };
}

export function stopToDraft(stop: ItineraryStop, defaultTimeZone = ""): StopDraft {
  return {
    dayDate: stop.dayDate,
    category: stop.category === "other" ? "activity" : stop.category,
    title: stop.title,
    savedPlaceId: stop.savedPlaceId ?? null,
    start: stop.start
      ? {
          enabled: true,
          date: stop.start.date,
          time: stop.start.time,
          timeZone: stop.start.timeZone ?? "",
        }
      : {
          enabled: false,
          date: stop.dayDate,
          time: "09:00",
          timeZone: defaultTimeZone,
        },
    end: stop.end
      ? {
          enabled: true,
          date: stop.end.date,
          time: stop.end.time,
          timeZone: stop.end.timeZone ?? "",
        }
      : {
          enabled: false,
          date: stop.start?.date ?? stop.dayDate,
          time: "10:30",
          timeZone: stop.start?.timeZone ?? defaultTimeZone,
        },
    durationMinutes: stop.durationMinutes != null ? String(stop.durationMinutes) : "",
    location: stop.location ? locationToDraft(stop.location) : createEmptyLocationDraft(),
    arrivalLocation: stop.arrivalLocation ? locationToDraft(stop.arrivalLocation) : createEmptyLocationDraft(),
    notes: stop.notes ?? "",
    bookings: stop.bookings.map((booking) => ({
      clientKey: booking.id,
      id: booking.id,
      provider: booking.provider ?? "",
      referenceCode: booking.referenceCode,
      url: booking.url ?? "",
      notes: booking.notes ?? "",
    })),
  };
}

export function locationToDraft(location: Location): LocationDraft {
  return {
    name: location.name,
    address: location.address ?? "",
    latitude: location.latitude == null ? "" : String(location.latitude),
    longitude: location.longitude == null ? "" : String(location.longitude),
    metadata: location.metadata,
  };
}

function buildLocation(
  draft: LocationDraft,
  fieldPrefix: "location" | "arrivalLocation",
  errors: FieldError[],
): Location | null {
  const name = draft.name.trim();
  const address = draft.address.trim();
  const latRaw = draft.latitude.trim();
  const lngRaw = draft.longitude.trim();
  const hasAny = Boolean(name || address || latRaw || lngRaw);

  if (!hasAny) return null;

  if (!name) {
    errors.push({ field: `${fieldPrefix}.name`, message: "Place name is required when adding a location." });
  } else if (name.length > 200) {
    errors.push({ field: `${fieldPrefix}.name`, message: "Keep the place name under 200 characters." });
  }

  if (address.length > 500) {
    errors.push({ field: `${fieldPrefix}.address`, message: "Keep the address under 500 characters." });
  }

  let latitude: number | null = null;
  let longitude: number | null = null;

  if ((latRaw.length > 0) !== (lngRaw.length > 0)) {
    errors.push({
      field: fieldPrefix,
      message: "Enter both latitude and longitude, or leave both blank.",
    });
  } else if (latRaw.length > 0 && lngRaw.length > 0) {
    const lat = Number(latRaw);
    const lng = Number(lngRaw);
    if (!Number.isFinite(lat) || lat < -90 || lat > 90) {
      errors.push({ field: `${fieldPrefix}.latitude`, message: "Latitude must be between -90 and 90." });
    } else {
      latitude = lat;
    }
    if (!Number.isFinite(lng) || lng < -180 || lng > 180) {
      errors.push({ field: `${fieldPrefix}.longitude`, message: "Longitude must be between -180 and 180." });
    } else {
      longitude = lng;
    }
  }

  return {
    name,
    address: address || null,
    latitude,
    longitude,
    ...(draft.metadata && { metadata: draft.metadata }),
  };
}

function buildMoment(
  draft: MomentDraft,
  fieldPrefix: "start" | "end",
  errors: FieldError[],
): LocalMoment | null {
  if (!draft.enabled) return null;

  const date = draft.date.trim();
  const time = draft.time.trim();
  const timeZone = draft.timeZone.trim();

  if (!parseIsoDateParts(date)) {
    errors.push({ field: `${fieldPrefix}.date`, message: "Enter a local date." });
  }
  if (!/^(?:[01]\d|2[0-3]):[0-5]\d$/.test(time)) {
    errors.push({ field: `${fieldPrefix}.time`, message: "Enter a time as HH:MM." });
  }
  if (timeZone && !isValidIanaTimeZone(timeZone)) {
    errors.push({
      field: `${fieldPrefix}.timeZone`,
      message: "Choose a valid time zone from the list (for example, Tokyo, Japan).",
    });
  }

  return {
    date,
    time,
    timeZone: timeZone || null,
  };
}

function buildBookings(bookings: BookingDraft[], errors: FieldError[]): BookingReferenceInput[] {
  const result: BookingReferenceInput[] = [];

  bookings.forEach((item, index) => {
    const provider = item.provider.trim();
    const referenceCode = item.referenceCode.trim();
    const url = item.url.trim();
    const notes = item.notes.trim();

    // Skip completely empty rows cleanly unless the user entered partial data.
    if (!provider && !referenceCode && !url && !notes) {
      return;
    }

    if (!referenceCode) {
      errors.push({
        field: `bookings[${index}].referenceCode`,
        message: "Reference code is required for each booking.",
      });
    } else if (referenceCode.length > 120) {
      errors.push({
        field: `bookings[${index}].referenceCode`,
        message: "Keep booking references under 120 characters.",
      });
    }

    if (url) {
      try {
        const parsed = new URL(url);
        if (parsed.protocol !== "http:" && parsed.protocol !== "https:") {
          errors.push({
            field: `bookings[${index}].url`,
            message: "Booking URL must start with http:// or https://.",
          });
        }
      } catch {
        errors.push({
          field: `bookings[${index}].url`,
          message: "Enter a valid URL starting with http:// or https://.",
        });
      }
    }

    result.push({
      id: item.id ?? null,
      provider: provider || null,
      referenceCode,
      url: url || null,
      notes: notes || null,
    });
  });

  return result;
}

export interface ParsedStopPayload {
  errors: FieldError[];
  createPayload: (expectedRevision: number) => CreateStopRequest;
  updatePayload: (expectedRevision: number) => UpdateStopRequest;
}

export function parseStopDraft(draft: StopDraft): ParsedStopPayload {
  const errors: FieldError[] = [];

  const title = draft.title.trim();
  if (!title) {
    errors.push({ field: "title", message: "Enter a stop title." });
  } else if (title.length > 200) {
    errors.push({ field: "title", message: "Keep the stop title under 200 characters." });
  }

  const dayDate = draft.dayDate.trim();
  if (!parseIsoDateParts(dayDate)) {
    errors.push({ field: "dayDate", message: "Choose an itinerary day." });
  }

  const start = buildMoment(draft.start, "start", errors);
  const end = buildMoment(draft.end, "end", errors);

  let durationMinutes: number | null = null;
  const rawDuration = draft.durationMinutes.trim();
  if (rawDuration) {
    const parsedDuration = Number(rawDuration);
    if (!Number.isInteger(parsedDuration) || parsedDuration < 1 || parsedDuration > 10_080) {
      errors.push({
        field: "durationMinutes",
        message: "Duration must be a whole number between 1 and 10080 minutes.",
      });
    } else {
      durationMinutes = parsedDuration;
    }
  }

  if (start && end && errors.length === 0) {
    const diffMs = compareLocalMoments(start, end);
    if (diffMs !== null && diffMs < 0) {
      errors.push({
        field: "end",
        message: "End time must not be earlier than start time.",
      });
    }
  }

  const location = buildLocation(draft.location, "location", errors);
  const arrivalLocation = buildLocation(draft.arrivalLocation, "arrivalLocation", errors);
  const notes = draft.notes.trim() ? draft.notes.trim() : null;
  if (notes && notes.length > 10_000) {
    errors.push({ field: "notes", message: "Keep notes under 10,000 characters." });
  }
  const bookings = buildBookings(draft.bookings, errors);

  return {
    errors,
    createPayload: (expectedRevision: number): CreateStopRequest => ({
      expectedRevision,
      dayDate,
      category: draft.category,
      title,
      savedPlaceId: draft.savedPlaceId ?? null,
      start,
      end,
      durationMinutes,
      location,
      arrivalLocation,
      notes,
      bookings,
    }),
    updatePayload: (expectedRevision: number): UpdateStopRequest => ({
      expectedRevision,
      dayDate,
      category: draft.category,
      title,
      savedPlaceId: draft.savedPlaceId ?? null,
      start,
      end,
      durationMinutes,
      location,
      arrivalLocation,
      notes,
      bookings,
    }),
  };
}

export function saveDraftBackup<T>(key: string, value: T): void {
  try {
    window.sessionStorage.setItem(key, JSON.stringify(value));
  } catch {
    // Ignore storage quota errors.
  }
}

export function loadDraftBackup<T>(key: string): T | null {
  try {
    const raw = window.sessionStorage.getItem(key);
    if (!raw) return null;
    return JSON.parse(raw) as T;
  } catch {
    return null;
  }
}

export function changedDraftFields<T extends object>(draft: T, original: T): Partial<T> {
  const keys = Object.keys(draft) as (keyof T)[];
  const changed: Partial<T> = {};
  for (const key of keys) {
    if (JSON.stringify(draft[key]) !== JSON.stringify(original[key])) changed[key] = draft[key];
  }
  return changed;
}

export function clearDraftBackup(key: string): void {
  try {
    window.sessionStorage.removeItem(key);
  } catch {
    // Ignore storage errors.
  }
}
