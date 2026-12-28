import coast from "../assets/maps/coast.webp";
import graphite from "../assets/maps/graphite.webp";
import lagoon from "../assets/maps/lagoon.webp";
import midnight from "../assets/maps/midnight.webp";
import parchment from "../assets/maps/parchment.webp";
import porcelain from "../assets/maps/porcelain.webp";
import type { BaseMap } from "./mapAppearance";
import type { ThemePreference } from "./theme";

export type SettingsSection = "Account" | "Devices" | "Appearance" | "Maps & directions" | "Instance";

export interface AdminSummary {
  userCount: number;
  pendingInviteCount: number;
}

export const mapBackgrounds: Record<BaseMap, string> = {
  Porcelain: porcelain,
  Coast: coast,
  Parchment: parchment,
  Lagoon: lagoon,
  Midnight: midnight,
  Graphite: graphite,
};

export function getInitials(name?: string | null): string {
  const cleaned = (name ?? "").trim();
  if (!cleaned) return "?";
  return cleaned
    .split(/\s+/)
    .slice(0, 2)
    .map((part) => Array.from(part)[0] ?? "")
    .join("")
    .toUpperCase();
}

export function isMobileDeviceName(deviceName?: string | null): boolean {
  if (!deviceName) return false;
  return /\b(android|iphone|ipad|ios|pixel|galaxy|mobile|phone)\b/i.test(deviceName);
}

export function formatThemeLabel(preference: ThemePreference): string {
  switch (preference) {
    case "light":
      return "Light";
    case "dark":
      return "Dark";
    case "system":
      return "System";
  }
}
