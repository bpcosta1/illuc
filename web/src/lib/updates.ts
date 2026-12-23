import type { UpdateStatus } from "../api/types";

export const UPDATE_COMMAND = "docker compose pull && docker compose up -d";

const VALID_STATUSES = new Set([
  "available",
  "current",
  "disabled",
  "unavailable",
  "checking",
]);

export function formatVersionLabel(version: string): string {
  const trimmed = version.trim();
  if (trimmed.length === 0) return trimmed;
  if (/^[vV]\d/.test(trimmed)) {
    return `v${trimmed.slice(1)}`;
  }
  if (/^\d/.test(trimmed)) {
    return `v${trimmed}`;
  }
  return trimmed;
}

export function normalizeVersion(version: string): string {
  const trimmed = version.trim();
  if (/^[vV]\d/.test(trimmed)) {
    return trimmed.slice(1);
  }
  return trimmed;
}

export function isValidUpdateStatusPayload(value: unknown): value is UpdateStatus {
  if (!value || typeof value !== "object") return false;
  const candidate = value as Record<string, unknown>;
  return (
    typeof candidate.installedVersion === "string" &&
    typeof candidate.status === "string" &&
    VALID_STATUSES.has(candidate.status) &&
    typeof candidate.channel === "string" &&
    typeof candidate.pinned === "boolean"
  );
}

export function isNewStableUpdateAvailable(
  update: UpdateStatus | null,
): update is UpdateStatus & { latestVersion: string } {
  if (!update || update.status !== "available") return false;
  if (typeof update.installedVersion !== "string" || typeof update.latestVersion !== "string") {
    return false;
  }
  const installed = update.installedVersion.trim();
  const latest = update.latestVersion.trim();
  if (installed.length === 0 || latest.length === 0) return false;
  return normalizeVersion(installed) !== normalizeVersion(latest);
}

export function sanitizeReleaseUrl(url: string | null | undefined): string | null {
  if (typeof url !== "string") return null;
  const trimmed = url.trim();
  if (trimmed.length === 0) return null;
  try {
    const parsed = new URL(trimmed);
    if (parsed.protocol === "https:" || parsed.protocol === "http:") {
      return parsed.href;
    }
    return null;
  } catch {
    return null;
  }
}
