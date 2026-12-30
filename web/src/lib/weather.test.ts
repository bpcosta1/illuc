import { afterEach, describe, expect, it, vi } from "vitest";
import type { DayWeather, ItineraryStop } from "../api/types";
import {
  TEMPERATURE_UNIT_STORAGE_KEY,
  WEATHER_MAX_STALE_MS,
  describeWeatherCode,
  formatPrecipitationMm,
  formatTemperature,
  formatWeatherFreshness,
  formatWindSpeed,
  getStopWeatherCue,
  isWeatherTooStale,
  readTemperatureUnitPreference,
  resolveTemperatureUnit,
  shouldShowWeatherLocation,
  writeTemperatureUnitPreference,
} from "./weather";

function makeStop(overrides: Partial<ItineraryStop> = {}): ItineraryStop {
  return {
    id: "stop-1",
    tripId: "trip-1",
    dayDate: "2027-05-14",
    position: 0,
    category: "activity",
    title: "Ribeira Walk",
    bookings: [],
    createdAt: "2027-05-01T10:00:00Z",
    updatedAt: "2027-05-01T10:00:00Z",
    ...overrides,
  };
}

function makeForecastDay(overrides: Partial<DayWeather> = {}): DayWeather {
  return {
    date: "2027-05-14",
    kind: "forecast",
    locationLabel: "Porto",
    latitude: 41.15,
    longitude: -8.61,
    timeZone: "Europe/Lisbon",
    weatherCode: 2,
    tempMinC: 11,
    tempMaxC: 18,
    precipitationProbabilityPct: 10,
    precipitationMm: 0,
    windSpeedMaxKmh: 14,
    uvIndexMax: 6,
    sunrise: "06:18",
    sunset: "20:42",
    hourly: [],
    ...overrides,
  };
}

afterEach(() => {
  vi.restoreAllMocks();
});

describe("weather helpers", () => {
  it("maps standard WMO weather codes to monochrome icons and labels", () => {
    expect(describeWeatherCode(0)).toEqual({ icon: "sun", label: "Clear" });
    expect(describeWeatherCode(1)).toEqual({ icon: "cloud-sun", label: "Partly cloudy" });
    expect(describeWeatherCode(2)).toEqual({ icon: "cloud-sun", label: "Partly cloudy" });
    expect(describeWeatherCode(3)).toEqual({ icon: "cloud", label: "Overcast" });
    expect(describeWeatherCode(45)).toEqual({ icon: "cloud-fog", label: "Fog" });
    expect(describeWeatherCode(48)).toEqual({ icon: "cloud-fog", label: "Fog" });
    expect(describeWeatherCode(53)).toEqual({ icon: "cloud-drizzle", label: "Drizzle" });
    expect(describeWeatherCode(63)).toEqual({ icon: "cloud-rain", label: "Rain" });
    expect(describeWeatherCode(73)).toEqual({ icon: "cloud-snow", label: "Snow" });
    expect(describeWeatherCode(81)).toEqual({ icon: "cloud-rain", label: "Showers" });
    expect(describeWeatherCode(85)).toEqual({ icon: "cloud-snow", label: "Snow showers" });
    expect(describeWeatherCode(95)).toEqual({ icon: "cloud-lightning", label: "Thunderstorm" });
    expect(describeWeatherCode(99)).toEqual({ icon: "cloud-lightning", label: "Thunderstorm" });
  });

  it("converts and formats temperatures, wind speeds, and precipitation", () => {
    expect(formatTemperature(18.4, "celsius")).toBe("18°");
    expect(formatTemperature(18, "fahrenheit")).toBe("64°");
    expect(formatTemperature(-0.2, "celsius")).toBe("0°");
    expect(formatTemperature(-17.8, "fahrenheit")).toBe("0°");

    expect(formatWindSpeed(14, "celsius")).toBe("14 km/h");
    expect(formatWindSpeed(14, "fahrenheit")).toBe("9 mph");

    expect(formatPrecipitationMm(0)).toBe("0 mm");
    expect(formatPrecipitationMm(0.05)).toBe("<0.1 mm");
    expect(formatPrecipitationMm(2.4)).toBe("2.4 mm");
  });

  it("infers Fahrenheit for US, LR, and MM locales in auto mode and persists preference", () => {
    expect(resolveTemperatureUnit("auto", "en-US")).toBe("fahrenheit");
    expect(resolveTemperatureUnit("auto", "en-LR")).toBe("fahrenheit");
    expect(resolveTemperatureUnit("auto", "my-MM")).toBe("fahrenheit");
    expect(resolveTemperatureUnit("auto", "en-GB")).toBe("celsius");
    expect(resolveTemperatureUnit("auto", "pt-PT")).toBe("celsius");
    expect(resolveTemperatureUnit("auto", "en")).toBe("celsius");

    expect(resolveTemperatureUnit("celsius", "en-US")).toBe("celsius");
    expect(resolveTemperatureUnit("fahrenheit", "pt-PT")).toBe("fahrenheit");

    expect(readTemperatureUnitPreference()).toBe("auto");
    writeTemperatureUnitPreference("fahrenheit");
    expect(window.localStorage.getItem(TEMPERATURE_UNIT_STORAGE_KEY)).toBe("fahrenheit");
    expect(readTemperatureUnitPreference()).toBe("fahrenheit");
  });

  it("formats relative freshness and enforces the 72-hour staleness cutoff", () => {
    const now = Date.parse("2027-05-14T12:00:00Z");
    expect(formatWeatherFreshness(now - 20_000, now)).toBe("Just now");
    expect(formatWeatherFreshness(now - 25 * 60_000, now)).toBe("Updated 25m ago");
    expect(formatWeatherFreshness(now - 4 * 3_600_000, now)).toBe("Updated 4h ago");
    expect(formatWeatherFreshness(now - 36 * 3_600_000, now)).toBe("Updated 1d ago");

    expect(isWeatherTooStale(now - WEATHER_MAX_STALE_MS, now)).toBe(false);
    expect(isWeatherTooStale(now - WEATHER_MAX_STALE_MS - 1, now)).toBe(true);
    expect(isWeatherTooStale("not-a-timestamp", now)).toBe(true);
  });

  it("shows multi-city weather location labels only when meaningfully different", () => {
    expect(shouldShowWeatherLocation({ locationLabel: "Lisbon" }, "Lisbon")).toBe(false);
    expect(shouldShowWeatherLocation({ locationLabel: "  lisbon " }, "Lisbon")).toBe(false);
    expect(shouldShowWeatherLocation({ locationLabel: "Sao Paulo" }, "São Paulo")).toBe(false);
    expect(shouldShowWeatherLocation({ locationLabel: "Lisbon" }, "Lisbon, Portugal")).toBe(false);
    expect(shouldShowWeatherLocation({ locationLabel: "Trip location" }, null)).toBe(false);
    expect(shouldShowWeatherLocation({ locationLabel: "Porto" }, "Lisbon")).toBe(true);
    expect(shouldShowWeatherLocation({ locationLabel: "Porto" }, null)).toBe(true);
  });

  it("computes stop-level weather cues only for timed forecast overlaps with significant weather", () => {
    const dayWithHourly = makeForecastDay({
      hourly: [
        { time: "10:00", weatherCode: 1, temperatureC: 17, precipitationProbabilityPct: 10, precipitationMm: 0 },
        { time: "12:00", weatherCode: 80, temperatureC: 17, precipitationProbabilityPct: 25, precipitationMm: 0.2 },
        { time: "14:00", weatherCode: 63, temperatureC: 15, precipitationProbabilityPct: 70, precipitationMm: 2.2 },
        { time: "15:00", weatherCode: 3, temperatureC: 16, precipitationProbabilityPct: 25, precipitationMm: 0.2 },
        { time: "16:00", weatherCode: 95, temperatureC: 15, precipitationProbabilityPct: 85, precipitationMm: 4.5 },
        { time: "18:00", weatherCode: 73, temperatureC: 1, precipitationProbabilityPct: 50, precipitationMm: 0.8 },
      ],
    });

    // Untimed stop stays uncluttered
    expect(getStopWeatherCue(makeStop({ start: null }), dayWithHourly)).toBeNull();

    // Typical weather days do not show hourly cues
    expect(
      getStopWeatherCue(
        makeStop({ start: { date: "2027-05-14", time: "14:00" } }),
        makeForecastDay({ kind: "typical", hourly: dayWithHourly.hourly }),
      ),
    ).toBeNull();

    // Mild overlapping hour stays uncluttered
    expect(
      getStopWeatherCue(
        makeStop({
          start: { date: "2027-05-14", time: "10:00" },
          end: { date: "2027-05-14", time: "12:00" },
        }),
        dayWithHourly,
      ),
    ).toBeNull();

    // Light passing shower below precipitation threshold stays uncluttered
    expect(
      getStopWeatherCue(
        makeStop({
          start: { date: "2027-05-14", time: "12:00" },
        }),
        dayWithHourly,
      ),
    ).toBeNull();

    // Default 1h window when only start.time is set overlaps 14:00 rain
    expect(
      getStopWeatherCue(
        makeStop({ start: { date: "2027-05-14", time: "14:30" } }),
        dayWithHourly,
      ),
    ).toMatchObject({ icon: "cloud-rain", label: "70%" });

    // Explicit durationMinutes stops before 16:00 storm
    expect(
      getStopWeatherCue(
        makeStop({
          start: { date: "2027-05-14", time: "15:00" },
          durationMinutes: 45,
        }),
        dayWithHourly,
      ),
    ).toBeNull();

    // Explicit end overlaps 16:00 thunderstorm
    expect(
      getStopWeatherCue(
        makeStop({
          start: { date: "2027-05-14", time: "15:30" },
          end: { date: "2027-05-14", time: "16:30" },
        }),
        dayWithHourly,
      ),
    ).toMatchObject({ icon: "cloud-lightning", label: "Storm" });

    // Snow code triggers snow cue even if probability < 60%
    expect(
      getStopWeatherCue(
        makeStop({
          start: { date: "2027-05-14", time: "18:00" },
        }),
        dayWithHourly,
      ),
    ).toMatchObject({ icon: "cloud-snow", label: "Snow" });
  });
});
