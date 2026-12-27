import { describe, expect, it } from "vitest";
import { dayColor, mapDaySlots, prioritizeRouteDays, routeLane } from "./mapDayComparison";

const days = [1, 2, 3].map(dayNumber => ({
  date: `2027-05-0${dayNumber}`, dayNumber, stops: [], isOutsideTripRange: false,
}));

describe("map day comparison", () => {
  it("compares nonconsecutive days without changing the focused day", () => {
    const shown = mapDaySlots(days, days[1]!.date, [days[0]!.date, days[2]!.date]);
    expect(shown).toEqual([days[0], days[2]]);
    expect(mapDaySlots(days, "all")).toEqual(days);
    expect(mapDaySlots(days, days[1]!.date, ["2026-03-01"])).toEqual([days[1]]);
    expect(prioritizeRouteDays(days, days[1]!.date)).toEqual([days[1], days[0], days[2]]);
    expect(new Set(days.map((_, i) => dayColor(i))).size).toBe(days.length);
  });

  it("keeps opposite directions in distinct screen lanes", () => {
    const line = [[-74, 40], [-73, 41]];
    expect(routeLane(line, 0, 1)).toBe(0);
    expect(routeLane(line, 0, 2)).toBe(-3.5);
    expect(routeLane(line, 1, 2)).toBe(3.5);
    expect(routeLane([...line].reverse(), 1, 2)).toBe(-3.5);
  });
});
