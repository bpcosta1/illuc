import type { DayWeather, ItineraryStop } from "../api/types";
import { isValidIanaTimeZone, parseIsoDateParts, zonedWallClockToEpochMs } from "./dates";

export type TemperatureUnitPreference = "auto" | "celsius" | "fahrenheit";
export type ResolvedTemperatureUnit = "celsius" | "fahrenheit";

export const TEMPERATURE_UNIT_STORAGE_KEY = "illuc.temperatureUnit";
export const WEATHER_MAX_STALE_MS = 72 * 60 * 60 * 1000;

const FAHRENHEIT_REGIONS = new Set(["US", "LR", "MM"]);
const HH_MM_RE = /^([01]\d|2[0-3]):([0-5]\d)$/;

export type WeatherIconName =
  | "sun"
  | "cloud-sun"
  | "cloud"
  | "cloud-fog"
  | "cloud-drizzle"
  | "cloud-rain"
  | "cloud-snow"
  | "cloud-lightning";

export interface WeatherCodeDescription {
  icon: WeatherIconName;
  label: string;
}

export interface StopWeatherCue {
  icon: WeatherIconName;
  label: string;
  ariaLabel: string;
  weatherCode: number;
  precipitationProbabilityPct: number | null;
  precipitationMm: number | null;
}

export function isTemperatureUnitPreference(
  value: unknown,
): value is TemperatureUnitPreference {
  return value === "auto" || value === "celsius" || value === "fahrenheit";
}

export function readTemperatureUnitPreference(): TemperatureUnitPreference {
  if (typeof window === "undefined") return "auto";
  try {
    const raw = window.localStorage.getItem(TEMPERATURE_UNIT_STORAGE_KEY);
    if (isTemperatureUnitPreference(raw)) return raw;
  } catch {
    // Ignore storage read errors in restricted environments.
  }
  return "auto";
}

export function writeTemperatureUnitPreference(
  preference: TemperatureUnitPreference,
): void {
  if (typeof window === "undefined") return;
  try {
    window.localStorage.setItem(TEMPERATURE_UNIT_STORAGE_KEY, preference);
  } catch {
    // Ignore storage write errors in restricted environments.
  }
}

function extractLocaleRegion(localeTag?: string | null): string | null {
  const trimmed = localeTag?.trim();
  if (!trimmed) return null;
  const normalized = trimmed.replace(/_/g, "-");
  try {
    const parsed = new Intl.Locale(normalized);
    if (parsed.region) {
      return parsed.region.toUpperCase();
    }
  } catch {
    // Fallback to subtag inspection below.
  }
  const parts = normalized.split("-");
  for (let i = 1; i < parts.length; i += 1) {
    const part = parts[i] ?? "";
    if (part.length === 1) break;
    if (/^[A-Za-z]{2}$/.test(part)) {
      return part.toUpperCase();
    }
  }
  return null;
}

function detectLocaleRegion(): string | null {
  if (typeof navigator !== "undefined") {
    const navRegion = extractLocaleRegion(navigator.language);
    if (navRegion) return navRegion;
  }
  try {
    const intlLocale = Intl.DateTimeFormat().resolvedOptions().locale;
    return extractLocaleRegion(intlLocale);
  } catch {
    return null;
  }
}

export function resolveTemperatureUnit(
  preference: TemperatureUnitPreference,
  locale?: string | null,
): ResolvedTemperatureUnit {
  if (preference === "celsius" || preference === "fahrenheit") {
    return preference;
  }
  const region = locale !== undefined ? extractLocaleRegion(locale) : detectLocaleRegion();
  if (region && FAHRENHEIT_REGIONS.has(region)) {
    return "fahrenheit";
  }
  return "celsius";
}

export function celsiusToFahrenheit(tempC: number): number {
  return (tempC * 9) / 5 + 32;
}

export function convertTemperature(
  tempC: number,
  unit: ResolvedTemperatureUnit,
): number {
  return unit === "fahrenheit" ? celsiusToFahrenheit(tempC) : tempC;
}

export function formatTemperature(
  tempC: number,
  unit: ResolvedTemperatureUnit,
): string {
  const converted = convertTemperature(tempC, unit);
  const rounded = Math.round(converted);
  const normalized = rounded === 0 ? 0 : rounded;
  return `${normalized}\u00B0`;
}

export function kmhToMph(kmh: number): number {
  return kmh * 0.621371;
}

export function formatWindSpeed(
  windKmh: number,
  unit: ResolvedTemperatureUnit,
): string {
  if (unit === "fahrenheit") {
    const mph = Math.round(kmhToMph(windKmh));
    return `${mph === 0 ? 0 : mph} mph`;
  }
  const kmh = Math.round(windKmh);
  return `${kmh === 0 ? 0 : kmh} km/h`;
}

export function formatPrecipitationMm(mm: number): string {
  if (!Number.isFinite(mm) || mm <= 0) return "0 mm";
  if (mm < 0.1) return "<0.1 mm";
  return `${mm.toFixed(1)} mm`;
}

export function formatUvIndex(uv: number): string {
  if (!Number.isFinite(uv) || uv <= 0) return "0";
  const rounded = Math.round(uv * 10) / 10;
  return Number.isInteger(rounded) ? String(rounded) : rounded.toFixed(1);
}

export function formatWeatherFreshness(
  fetchedAt: string | number,
  nowMs: number = Date.now(),
): string {
  const fetchedMs =
    typeof fetchedAt === "number" ? fetchedAt : Date.parse(fetchedAt);
  if (!Number.isFinite(fetchedMs)) return "";
  const ageMs = nowMs - fetchedMs;
  if (ageMs < 60_000) return "Just now";
  const minutes = Math.floor(ageMs / 60_000);
  if (minutes < 60) return `Updated ${minutes}m ago`;
  const hours = Math.floor(minutes / 60);
  if (hours < 24) return `Updated ${hours}h ago`;
  const days = Math.floor(hours / 24);
  return `Updated ${days}d ago`;
}

export function isWeatherTooStale(
  fetchedAt: string | number,
  nowMs: number = Date.now(),
): boolean {
  const fetchedMs =
    typeof fetchedAt === "number" ? fetchedAt : Date.parse(fetchedAt);
  if (!Number.isFinite(fetchedMs)) return true;
  return nowMs - fetchedMs > WEATHER_MAX_STALE_MS;
}

export function describeWeatherCode(code: number): WeatherCodeDescription {
  if (code === 0) return { icon: "sun", label: "Clear" };
  if (code === 1 || code === 2) return { icon: "cloud-sun", label: "Partly cloudy" };
  if (code === 3) return { icon: "cloud", label: "Overcast" };
  if (code === 45 || code === 48) return { icon: "cloud-fog", label: "Fog" };
  if (code >= 51 && code <= 57) return { icon: "cloud-drizzle", label: "Drizzle" };
  if (code >= 61 && code <= 67) return { icon: "cloud-rain", label: "Rain" };
  if (code >= 71 && code <= 77) return { icon: "cloud-snow", label: "Snow" };
  if (code >= 80 && code <= 82) return { icon: "cloud-rain", label: "Showers" };
  if (code >= 85 && code <= 86) return { icon: "cloud-snow", label: "Snow showers" };
  if (code >= 95 && code <= 99) return { icon: "cloud-lightning", label: "Thunderstorm" };
  return { icon: "cloud", label: "Cloudy" };
}

function normalizeLocationName(value: string): string {
  return value
    .normalize("NFKD")
    .replace(/[\u0300-\u036f]/g, "")
    .trim()
    .replace(/\s+/g, " ")
    .toLowerCase();
}

export function shouldShowWeatherLocation(
  dayWeather: Pick<DayWeather, "locationLabel">,
  destinationName?: string | null,
): boolean {
  const label = normalizeLocationName(dayWeather.locationLabel ?? "");
  if (!label || label === "trip location") return false;
  const dest = normalizeLocationName(destinationName ?? "");
  if (!dest) return true;
  if (label === dest) return false;
  if (dest.startsWith(`${label},`) || label.startsWith(`${dest},`)) {
    return false;
  }
  return true;
}

function parseMinutesOfDay(time: string): number | null {
  const match = HH_MM_RE.exec(time.trim());
  if (!match) return null;
  return Number(match[1]) * 60 + Number(match[2]);
}

function isSnowCode(code: number): boolean {
  return (code >= 71 && code <= 77) || (code >= 85 && code <= 86);
}

export function getStopWeatherCue(
  stop: ItineraryStop,
  dayWeather?: DayWeather | null,
): StopWeatherCue | null {
  if (!dayWeather || dayWeather.kind !== "forecast") return null;
  const hourly = dayWeather.hourly;
  if (!hourly || hourly.length === 0) return null;
  if (!stop.start?.time) return null;

  const startTimeMinutes = parseMinutesOfDay(stop.start.time);
  if (startTimeMinutes === null) return null;

  const useEpochOverlap = Boolean(
    stop.start.timeZone &&
      dayWeather.timeZone &&
      stop.start.timeZone !== dayWeather.timeZone &&
      isValidIanaTimeZone(stop.start.timeZone) &&
      isValidIanaTimeZone(dayWeather.timeZone),
  );

  const overlapping = hourly.filter((point) => {
    const ptMinutes = parseMinutesOfDay(point.time);
    if (ptMinutes === null) return false;

    if (useEpochOverlap && stop.start && dayWeather.timeZone) {
      const stopStartMs = zonedWallClockToEpochMs(stop.start);
      if (stopStartMs === null) return false;

      let stopEndMs: number | null = null;
      if (stop.end?.time && parseIsoDateParts(stop.end.date)) {
        stopEndMs = zonedWallClockToEpochMs(stop.end);
      }
      if (stopEndMs === null || stopEndMs <= stopStartMs) {
        const duration =
          stop.durationMinutes && stop.durationMinutes > 0
            ? stop.durationMinutes
            : 60;
        stopEndMs = stopStartMs + duration * 60_000;
      }

      const ptStartMs = zonedWallClockToEpochMs({
        date: dayWeather.date,
        time: point.time,
        timeZone: dayWeather.timeZone,
      });
      if (ptStartMs === null) return false;
      const ptEndMs = ptStartMs + 60 * 60_000;
      return ptStartMs < stopEndMs && ptEndMs > stopStartMs;
    }

    const startDate = stop.start?.date || stop.dayDate;
    if (startDate > dayWeather.date) return false;

    const windowStartMin = startDate < dayWeather.date ? 0 : startTimeMinutes;
    let windowEndMin: number | null = null;

    if (stop.end?.time) {
      const endDate = stop.end.date || startDate;
      if (endDate < dayWeather.date) return false;
      if (endDate > dayWeather.date) {
        windowEndMin = 1440;
      } else {
        const parsedEnd = parseMinutesOfDay(stop.end.time);
        if (parsedEnd !== null && parsedEnd > windowStartMin) {
          windowEndMin = parsedEnd;
        }
      }
    } else if (startDate < dayWeather.date) {
      return false;
    }

    if (windowEndMin === null) {
      const duration =
        stop.durationMinutes && stop.durationMinutes > 0
          ? stop.durationMinutes
          : 60;
      windowEndMin = Math.min(1440, windowStartMin + duration);
    }

    return ptMinutes < windowEndMin && ptMinutes + 60 > windowStartMin;
  });

  if (overlapping.length === 0) return null;

  const significant = overlapping.filter(
    (point) =>
      (point.precipitationProbabilityPct ?? 0) >= 60 ||
      (point.precipitationMm ?? 0) >= 1.5 ||
      isSnowCode(point.weatherCode) ||
      point.weatherCode >= 95,
  );
  if (significant.length === 0) return null;

  let maxProb: number | null = null;
  let maxMm: number | null = null;
  let worstCode = 0;

  for (const point of significant) {
    if (point.precipitationProbabilityPct != null) {
      maxProb =
        maxProb === null
          ? point.precipitationProbabilityPct
          : Math.max(maxProb, point.precipitationProbabilityPct);
    }
    if (point.precipitationMm != null) {
      maxMm =
        maxMm === null
          ? point.precipitationMm
          : Math.max(maxMm, point.precipitationMm);
    }
    if (point.weatherCode > worstCode) {
      worstCode = point.weatherCode;
    }
  }

  if (worstCode >= 95) {
    const pctText = maxProb != null ? ` (${maxProb}%)` : "";
    return {
      icon: "cloud-lightning",
      label: "Storm",
      ariaLabel: `Thunderstorm expected during ${stop.title}${pctText}. Open weather details`,
      weatherCode: worstCode,
      precipitationProbabilityPct: maxProb,
      precipitationMm: maxMm,
    };
  }

  if (isSnowCode(worstCode)) {
    const pctText = maxProb != null ? ` (${maxProb}%)` : "";
    return {
      icon: "cloud-snow",
      label: "Snow",
      ariaLabel: `Snow expected during ${stop.title}${pctText}. Open weather details`,
      weatherCode: worstCode,
      precipitationProbabilityPct: maxProb,
      precipitationMm: maxMm,
    };
  }

  const icon: WeatherIconName =
    worstCode >= 51 ? describeWeatherCode(worstCode).icon : "cloud-rain";
  const conditionText =
    worstCode >= 51 ? describeWeatherCode(worstCode).label : "Rain";

  const label =
    maxProb != null && maxProb >= 20
      ? `${maxProb}%`
      : maxMm != null && maxMm >= 1.5
        ? formatPrecipitationMm(maxMm)
        : conditionText;

  const detailParts = [
    conditionText,
    maxProb != null && maxProb >= 20 ? `${maxProb}% chance of precipitation` : null,
    maxMm != null && maxMm >= 1.5 ? formatPrecipitationMm(maxMm) : null,
  ].filter(Boolean);

  return {
    icon,
    label,
    ariaLabel: `${detailParts.join(", ")} during ${stop.title}. Open weather details`,
    weatherCode: worstCode,
    precipitationProbabilityPct: maxProb,
    precipitationMm: maxMm,
  };
}
