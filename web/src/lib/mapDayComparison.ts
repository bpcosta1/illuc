import type { TripDaySlot } from "./dates";

const colors = ["#185ac8", "#ad410a", "#09765f", "#793abb", "#9d2856", "#4b6217", "#006a87", "#733f2a"];

export function dayColor(index: number) {
  return colors[Math.max(0, index) % colors.length]!;
}

export function mapDaySlots(days: TripDaySlot[], focused: string, visible?: readonly string[]) {
  const selected = visible && days.filter(day => visible.includes(day.date));
  if (selected?.length) return selected;
  return days.filter(day => focused === "all" || focused === day.date);
}

export function prioritizeRouteDays(days: TripDaySlot[], focused: string) {
  return [...days.filter(day => day.date === focused), ...days.filter(day => day.date !== focused)];
}

export function routeLane(points: number[][], index: number, days: number) {
  if (days < 2) return 0;
  const [a, b] = [points[0]!, points.at(-1)!];
  const direction = a[0]! < b[0]! || (a[0] === b[0] && a[1]! <= b[1]!) ? 1 : -1;
  return direction * (index - (days - 1) / 2) * Math.min(7, 42 / (days - 1));
}

export function nearbyDistanceMeters(a: [number, number], b: [number, number]) {
  const rad = Math.PI / 180;
  const h = Math.sin((b[1] - a[1]) * rad / 2) ** 2 +
    Math.cos(a[1] * rad) * Math.cos(b[1] * rad) * Math.sin((b[0] - a[0]) * rad / 2) ** 2;
  return 12_742_000 * Math.asin(Math.sqrt(Math.min(1, h)));
}
