import { describe, expect, it } from "vitest";
import { isValidIanaTimeZone } from "./dates";
import { ISO_COUNTRIES } from "./timezonesData";
import {
  formatTimeZoneFriendly,
  getTimeZoneCatalog,
  getTimeZoneOffsetInfo,
  normalizeSearchText,
  resolveCanonicalTimeZone,
  searchTimeZones,
} from "./timezones";

describe("local timezone catalog and search", () => {
  it("prioritizes Warsaw, Poland (Europe/Warsaw) first for Pol, Poland, Warsaw, Warszawa, and Polish cities", () => {
    const queries = [
      "Pol",
      "pol",
      "Poland",
      "Polska",
      "Warsaw",
      "Warszawa",
      "Kraków",
      "Krakow",
      "Gdańsk",
      "Gdansk",
      "Łódź",
      "Lodz",
      "Europe/Warsaw",
    ];

    for (const query of queries) {
      const results = searchTimeZones(query, { referenceDate: "2026-07-15", limit: 10 });
      expect(results.length, `Expected results for "${query}"`).toBeGreaterThan(0);
      expect(results[0]?.entry.id, `Expected Europe/Warsaw first for "${query}"`).toBe(
        "Europe/Warsaw",
      );
      expect(results[0]?.entry.label).toBe("Warsaw, Poland");
    }

    // Ensure irrelevant substring matches never outrank Poland for "Pol"
    const polResults = searchTimeZones("Pol", { limit: 10 });
    const topIds = polResults.slice(0, 3).map((r) => r.entry.id);
    expect(topIds[0]).toBe("Europe/Warsaw");
    expect(topIds).not.toContain("Africa/Tripoli");
    expect(topIds).not.toContain("America/Indianapolis");
    expect(topIds).not.toContain("Europe/Simferopol");
  });

  it("matches international countries, cities, diacritics, and aliases accurately", () => {
    const cases: Array<[query: string, expectedFirstId: string]> = [
      ["Sao Paulo", "America/Sao_Paulo"],
      ["São Paulo", "America/Sao_Paulo"],
      ["Rio de Janeiro", "America/Sao_Paulo"],
      ["Zurich", "Europe/Zurich"],
      ["Zürich", "Europe/Zurich"],
      ["Geneva", "Europe/Zurich"],
      ["Kyoto", "Asia/Tokyo"],
      ["Japan", "Asia/Tokyo"],
      ["Lisboa", "Europe/Lisbon"],
      ["Portugal", "Europe/Lisbon"],
      ["UK", "Europe/London"],
      ["United Kingdom", "Europe/London"],
      ["Munich", "Europe/Berlin"],
      ["München", "Europe/Berlin"],
      ["Barcelona", "Europe/Madrid"],
      ["Tenerife", "Atlantic/Canary"],
      ["Mumbai", "Asia/Kolkata"],
      ["New York", "America/New_York"],
      ["San Francisco", "America/Los_Angeles"],
      ["Montreal", "America/Toronto"],
      ["Montréal", "America/Toronto"],
      ["Bali", "Asia/Makassar"],
      ["Czechia", "Europe/Prague"],
      ["Türkiye", "Europe/Istanbul"],
      ["Turkiye", "Europe/Istanbul"],
      ["Kiev", "Europe/Kyiv"],
      ["Seoul", "Asia/Seoul"],
      ["South Korea", "Asia/Seoul"],
      ["UTC", "UTC"],
    ];

    for (const [query, expectedId] of cases) {
      const results = searchTimeZones(query, { limit: 5 });
      expect(results[0]?.entry.id, `Expected ${expectedId} first for "${query}"`).toBe(expectedId);
    }
  });

  it("ranks primary US hubs ahead of minor county zones for USA / United States", () => {
    const results = searchTimeZones("United States", { limit: 6 });
    const ids = results.map((r) => r.entry.id);
    expect(ids).toContain("America/New_York");
    expect(ids).toContain("America/Los_Angeles");
    expect(ids).toContain("America/Chicago");
    expect(ids).not.toContain("America/Indiana/Vevay");
  });

  it("computes accurate date-aware UTC offsets across winter and summer DST dates", () => {
    expect(getTimeZoneOffsetInfo("Europe/Warsaw", "2026-01-15").offsetLabel).toBe("UTC+1");
    expect(getTimeZoneOffsetInfo("Europe/Warsaw", "2026-07-15").offsetLabel).toBe("UTC+2");

    expect(getTimeZoneOffsetInfo("America/New_York", "2026-01-15").offsetLabel).toBe("UTC-5");
    expect(getTimeZoneOffsetInfo("America/New_York", "2026-07-15").offsetLabel).toBe("UTC-4");

    expect(getTimeZoneOffsetInfo("Asia/Kolkata", "2026-07-15").offsetLabel).toBe("UTC+5:30");
    expect(getTimeZoneOffsetInfo("Asia/Kathmandu", "2026-07-15").offsetLabel).toBe("UTC+5:45");
    expect(getTimeZoneOffsetInfo("UTC", "2026-07-15").offsetLabel).toBe("UTC+0");
  });

  it("supports UTC offset search and canonical IANA resolution", () => {
    const plus530 = searchTimeZones("UTC+5:30", { referenceDate: "2026-07-15", limit: 10 });
    expect(plus530.some((r) => r.entry.id === "Asia/Kolkata")).toBe(true);

    expect(resolveCanonicalTimeZone("europe/warsaw")).toBe("Europe/Warsaw");
    expect(resolveCanonicalTimeZone("Asia/Tokyo")).toBe("Asia/Tokyo");
    expect(resolveCanonicalTimeZone("Not/A_Zone")).toBeNull();

    expect(formatTimeZoneFriendly("Europe/Warsaw")).toBe("Warsaw, Poland");
    expect(formatTimeZoneFriendly("UTC")).toBe("UTC");
  });

  it("normalizes non-decomposing Latin diacritics reliably", () => {
    expect(normalizeSearchText("Łódź")).toBe("lodz");
    expect(normalizeSearchText("København")).toBe("kobenhavn");
    expect(normalizeSearchText("Zürich")).toBe("zurich");
    expect(normalizeSearchText("São Paulo")).toBe("sao paulo");
  });

  it("covers all inhabited ISO countries with valid IANA zones", () => {
    const catalog = getTimeZoneCatalog();
    expect(catalog.length).toBeGreaterThanOrEqual(418);

    for (const entry of catalog) {
      expect(isValidIanaTimeZone(entry.id), `Invalid IANA id: ${entry.id}`).toBe(true);
    }

    const coveredCountries = new Set(catalog.map((e) => e.countryCode).filter(Boolean));
    // All 247 inhabited ISO 3166 countries/territories (excluding uninhabited BV and HM)
    for (const code of Object.keys(ISO_COUNTRIES)) {
      if (code === "BV" || code === "HM") continue;
      expect(coveredCountries.has(code), `Missing country coverage for ${code}`).toBe(true);
    }
  });
});
