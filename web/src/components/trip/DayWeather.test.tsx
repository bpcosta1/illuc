import { render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { describe, expect, it } from "vitest";
import { App } from "../../App";
import type { TripWeatherResponse } from "../../api/types";
import { installMockApi } from "../../test/app/fixtures/installMockApi";
import { jsonResponse } from "../../test/app/fixtures/mockTripData";

function buildTestWeather(tripId: string): TripWeatherResponse {
  return {
    tripId,
    fetchedAt: new Date(Date.now() - 25 * 60_000).toISOString(),
    attribution: ["Weather data by Open-Meteo", "CC BY 4.0"],
    days: [
      {
        date: "2027-05-14",
        kind: "forecast",
        locationLabel: "Porto",
        latitude: 41.15,
        longitude: -8.61,
        timeZone: "Europe/Lisbon",
        weatherCode: 63,
        tempMinC: 11,
        tempMaxC: 18,
        precipitationProbabilityPct: 70,
        precipitationMm: 4.2,
        windSpeedMaxKmh: 14,
        uvIndexMax: 5,
        sunrise: "06:18",
        sunset: "20:42",
        hourly: [
          {
            time: "09:00",
            weatherCode: 1,
            temperatureC: 14,
            precipitationProbabilityPct: 10,
            precipitationMm: 0,
            windSpeedKmh: 8,
          },
          {
            time: "14:00",
            weatherCode: 63,
            temperatureC: 18,
            precipitationProbabilityPct: 70,
            precipitationMm: 2.4,
            windSpeedKmh: 14,
          },
          {
            time: "18:00",
            weatherCode: 95,
            temperatureC: 16,
            precipitationProbabilityPct: 85,
            precipitationMm: 3.1,
            windSpeedKmh: 22,
          },
        ],
      },
      {
        date: "2027-05-15",
        kind: "typical",
        locationLabel: "Lisbon",
        latitude: 38.72,
        longitude: -9.14,
        timeZone: "Europe/Lisbon",
        weatherCode: 2,
        tempMinC: 14,
        tempMaxC: 22,
        precipitationProbabilityPct: 15,
        precipitationMm: 0.4,
        sampleYears: 5,
      },
    ],
  };
}

function setupTripWithWeather() {
  const tripId = "99999999-9999-4999-8999-999999999991";
  installMockApi({
    trips: new Map([
      [
        tripId,
        {
          trip: {
            id: tripId,
            title: "Portugal Spring",
            destination: { name: "Lisbon", latitude: 38.72, longitude: -9.14 },
            startDate: "2027-05-14",
            endDate: "2027-05-15",
            homeTimeZone: "Europe/Lisbon",
            revision: 1,
            createdAt: "2027-05-01T10:00:00Z",
            updatedAt: "2027-05-01T10:00:00Z",
            role: "owner",
            memberCount: 1,
          },
          stops: [
            {
              id: "stop-dry",
              tripId,
              dayDate: "2027-05-14",
              position: 0,
              category: "activity",
              title: "Morning Coffee",
              start: { date: "2027-05-14", time: "09:00", timeZone: "Europe/Lisbon" },
              end: { date: "2027-05-14", time: "10:00", timeZone: "Europe/Lisbon" },
              bookings: [],
              createdAt: "2027-05-01T10:00:00Z",
              updatedAt: "2027-05-01T10:00:00Z",
            },
            {
              id: "stop-rain",
              tripId,
              dayDate: "2027-05-14",
              position: 1,
              category: "activity",
              title: "Ribeira River Walk",
              start: { date: "2027-05-14", time: "14:00", timeZone: "Europe/Lisbon" },
              end: { date: "2027-05-14", time: "15:30", timeZone: "Europe/Lisbon" },
              bookings: [],
              createdAt: "2027-05-01T10:00:00Z",
              updatedAt: "2027-05-01T10:00:00Z",
            },
            {
              id: "stop-untimed",
              tripId,
              dayDate: "2027-05-14",
              position: 2,
              category: "food",
              title: "Flexible Dinner",
              bookings: [],
              createdAt: "2027-05-01T10:00:00Z",
              updatedAt: "2027-05-01T10:00:00Z",
            },
            {
              id: "stop-storm",
              tripId,
              dayDate: "2027-05-14",
              position: 3,
              category: "activity",
              title: "Sunset Viewpoint",
              start: { date: "2027-05-14", time: "18:00", timeZone: "Europe/Lisbon" },
              bookings: [],
              createdAt: "2027-05-01T10:00:00Z",
              updatedAt: "2027-05-01T10:00:00Z",
            },
          ],
          weather: buildTestWeather(tripId),
        },
      ],
    ]),
  });

  window.localStorage.setItem("illuc.sessionToken", "tok-live-1");
  window.localStorage.setItem("illuc.temperatureUnit", "celsius");
  window.history.replaceState({}, "", `/trips/${tripId}`);
  return tripId;
}

describe("Trip day and stop weather UI", () => {
  it("renders forecast and typical day pills, opens detail dialog, restores focus on Escape, and shows stop cues", async () => {
    const user = userEvent.setup();
    setupTripWithWeather();

    render(<App />);
    await screen.findByRole("heading", { name: "Portugal Spring" });

    // Default selection shows Day 1; switch to All days to view both forecast and typical pills together
    const forecastPill = await screen.findByRole("button", {
      name: /Forecast for Porto: Rain, high 18°, low 11°\. 70% chance of precipitation/i,
    });
    expect(forecastPill).toHaveTextContent("Porto · 18° / 11° · 70%");

    await user.click(screen.getByRole("button", { name: "All days" }));

    const allDaysForecastPill = await screen.findByRole("button", {
      name: /Forecast for Porto: Rain, high 18°, low 11°\. 70% chance of precipitation/i,
    });

    // Same-city typical pill omits duplicate destination prefix
    const typicalPill = screen.getByRole("button", {
      name: /Typical weather: Partly cloudy, 14° to 22°/i,
    });
    expect(typicalPill).toHaveTextContent("Typical · 14°-22°");
    expect(typicalPill).not.toHaveTextContent("Lisbon");

    // PlanDateStrip remains uncluttered by weather temperatures
    const dateNav = screen.getByRole("navigation", { name: "Filter itinerary by day" });
    expect(within(dateNav).queryByText(/18°/)).not.toBeInTheDocument();

    // Stop-level cues appear only for overlapping rainy/stormy timed stops
    const dryRow = document.getElementById("itinerary-stop-stop-dry")!;
    expect(within(dryRow).queryByRole("button", { name: /precipitation|Thunderstorm/i })).not.toBeInTheDocument();

    const untimedRow = document.getElementById("itinerary-stop-stop-untimed")!;
    expect(within(untimedRow).queryByRole("button", { name: /precipitation|Thunderstorm/i })).not.toBeInTheDocument();

    const rainRow = document.getElementById("itinerary-stop-stop-rain")!;
    const rainCue = within(rainRow).getByRole("button", { name: /Rain, 70% chance of precipitation, 2\.4 mm during Ribeira River Walk/i });
    expect(rainCue).toHaveTextContent("70%");

    const stormRow = document.getElementById("itinerary-stop-stop-storm")!;
    const stormCue = within(stormRow).getByRole("button", { name: /Thunderstorm expected during Sunset Viewpoint/i });
    expect(stormCue).toHaveTextContent("Storm");

    // Opening forecast detail dialog shows hourly strip, stats, freshness, and attribution
    await user.click(allDaysForecastPill);
    const dialog = await screen.findByRole("dialog", { name: /Fri, May 14, 2027/i });
    expect(within(dialog).getByText("Porto")).toBeVisible();
    expect(within(dialog).getByText("Rain")).toBeVisible();
    expect(within(dialog).getByText("70% · 4.2 mm")).toBeVisible();
    expect(within(dialog).getByText("14 km/h")).toBeVisible();
    expect(within(dialog).getByText("06:18")).toBeVisible();
    expect(within(dialog).getByText("20:42")).toBeVisible();
    expect(within(dialog).getByText("09:00")).toBeVisible();
    expect(within(dialog).getByText("14:00")).toBeVisible();
    expect(within(dialog).queryByText("10%")).not.toBeInTheDocument();
    expect(within(dialog).getByText("70%")).toBeVisible();
    expect(within(dialog).getByText("Updated 25m ago")).toBeVisible();
    expect(within(dialog).getByText("Weather data by Open-Meteo")).toBeVisible();
    expect(within(dialog).getByText("CC BY 4.0")).toBeVisible();

    // Pressing Escape dismisses the modal and restores focus to the trigger pill
    await user.keyboard("{Escape}");
    await waitFor(() => {
      expect(screen.queryByRole("dialog")).not.toBeInTheDocument();
    });
    expect(allDaysForecastPill).toHaveFocus();

    // Clicking stop cue opens the day's weather detail dialog and restores focus on Escape
    await user.click(stormCue);
    expect(await screen.findByRole("dialog", { name: /Fri, May 14, 2027/i })).toBeVisible();
    await user.keyboard("{Escape}");
    expect(stormCue).toHaveFocus();

    // Typical weather dialog shows badge and historical average note
    await user.click(typicalPill);
    const typicalDialog = await screen.findByRole("dialog", { name: /Sat, May 15, 2027/i });
    expect(within(typicalDialog).getByText("Typical weather")).toBeVisible();
    expect(
      within(typicalDialog).getByText(
        /Based on 5-year historical average for this time of year\. Live forecast becomes available within 16 days\./i,
      ),
    ).toBeVisible();
  });

  it("updates rendered trip temperatures from Celsius to Fahrenheit when changed in Settings", async () => {
    const user = userEvent.setup();
    setupTripWithWeather();

    render(<App />);
    await screen.findByRole("heading", { name: "Portugal Spring" });
    await screen.findByRole("button", {
      name: /Forecast for Porto: Rain, high 18°, low 11°/i,
    });

    await user.click(await screen.findByRole("link", { name: "Back to trips" }));
    await user.click(await screen.findByRole("button", { name: "Account menu" }));
    await user.click(screen.getByRole("button", { name: "Settings" }));
    await user.click(await screen.findByRole("tab", { name: "Appearance" }));
    await user.click(screen.getByRole("button", { name: "Fahrenheit (°F)" }));
    expect(window.localStorage.getItem("illuc.temperatureUnit")).toBe("fahrenheit");

    await user.click(screen.getByRole("button", { name: "All trips" }));
    await user.click(await screen.findByRole("button", { name: /Portugal Spring/i }));

    const forecastPill = await screen.findByRole("button", {
      name: /Forecast for Porto: Rain, high 64°, low 52°/i,
    });
    expect(forecastPill).toHaveTextContent("Porto · 64° / 52° · 70%");

    await user.click(forecastPill);
    const dialog = await screen.findByRole("dialog", { name: /Fri, May 14, 2027/i });
    expect(within(dialog).getByText("9 mph")).toBeVisible();

    // Close dialog via Close button and confirm focus returns to the pill
    await user.click(within(dialog).getByRole("button", { name: "Close dialog" }));
    await waitFor(() => {
      expect(screen.queryByRole("dialog")).not.toBeInTheDocument();
    });
    expect(forecastPill).toHaveFocus();
  });

  it("omits weather silently without error banners when the weather endpoint returns 503", async () => {
    const tripId = "99999999-9999-4999-8999-999999999992";
    installMockApi({
      weatherCapability: true,
      weatherResponse: () =>
        jsonResponse(
          { code: "weather_unavailable", message: "Weather provider unavailable." },
          503,
        ),
      trips: new Map([
        [
          tripId,
          {
            trip: {
              id: tripId,
              title: "Silent Weather Fallback",
              destination: { name: "Porto", latitude: 41.15, longitude: -8.61 },
              startDate: "2027-05-14",
              endDate: "2027-05-15",
              homeTimeZone: "Europe/Lisbon",
              revision: 1,
              createdAt: "2027-05-01T10:00:00Z",
              updatedAt: "2027-05-01T10:00:00Z",
              role: "owner",
              memberCount: 1,
            },
            stops: [
              {
                id: "stop-fallback",
                tripId,
                dayDate: "2027-05-14",
                position: 0,
                category: "activity",
                title: "Clerigos Tower",
                start: { date: "2027-05-14", time: "10:00", timeZone: "Europe/Lisbon" },
                bookings: [],
                createdAt: "2027-05-01T10:00:00Z",
                updatedAt: "2027-05-01T10:00:00Z",
              },
            ],
          },
        ],
      ]),
    });

    window.localStorage.setItem("illuc.sessionToken", "tok-live-1");
    window.history.replaceState({}, "", `/trips/${tripId}`);

    render(<App />);
    await screen.findByRole("heading", { name: "Silent Weather Fallback" });
    await screen.findByText("Clerigos Tower");
    expect(screen.queryByRole("alert")).not.toBeInTheDocument();
    expect(screen.queryByRole("button", { name: /Open weather details/i })).not.toBeInTheDocument();
  });
});
