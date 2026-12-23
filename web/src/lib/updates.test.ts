import { describe, expect, it } from "vitest";
import type { UpdateStatus } from "../api/types";
import {
  UPDATE_COMMAND,
  formatVersionLabel,
  isNewStableUpdateAvailable,
  isValidUpdateStatusPayload,
  normalizeVersion,
  sanitizeReleaseUrl,
} from "./updates";

describe("updates helpers", () => {
  it("formats semver versions with a single v prefix and leaves non-numeric labels intact", () => {
    expect(formatVersionLabel("1.2.0")).toBe("v1.2.0");
    expect(formatVersionLabel("v1.3.0")).toBe("v1.3.0");
    expect(formatVersionLabel("V2.0.1")).toBe("v2.0.1");
    expect(formatVersionLabel(" 0.1.0 ")).toBe("v0.1.0");
    expect(formatVersionLabel("dev")).toBe("dev");
  });

  it("normalizes leading v for version comparisons", () => {
    expect(normalizeVersion("v1.2.0")).toBe("1.2.0");
    expect(normalizeVersion("1.2.0")).toBe("1.2.0");
    expect(normalizeVersion("dev")).toBe("dev");
  });

  it("only marks an update available when status is available and latest differs from installed", () => {
    const base: UpdateStatus = {
      installedVersion: "1.2.0",
      latestVersion: "1.3.0",
      status: "available",
      channel: "latest",
      pinned: false,
    };

    expect(isNewStableUpdateAvailable(base)).toBe(true);
    expect(isNewStableUpdateAvailable({ ...base, status: "current" })).toBe(false);
    expect(isNewStableUpdateAvailable({ ...base, status: "disabled" })).toBe(false);
    expect(isNewStableUpdateAvailable({ ...base, status: "unavailable" })).toBe(false);
    expect(isNewStableUpdateAvailable({ ...base, status: "checking" })).toBe(false);
    expect(isNewStableUpdateAvailable({ ...base, latestVersion: undefined })).toBe(false);
    expect(isNewStableUpdateAvailable({ ...base, latestVersion: "   " })).toBe(false);
    expect(isNewStableUpdateAvailable({ ...base, latestVersion: "1.2.0" })).toBe(false);
    expect(isNewStableUpdateAvailable({ ...base, latestVersion: "v1.2.0" })).toBe(false);
    expect(isNewStableUpdateAvailable(null)).toBe(false);
  });

  it("validates UpdateStatus payloads defensively", () => {
    expect(
      isValidUpdateStatusPayload({
        installedVersion: "1.2.0",
        latestVersion: "1.3.0",
        status: "available",
        channel: "1",
        pinned: false,
      }),
    ).toBe(true);

    expect(isValidUpdateStatusPayload(null)).toBe(false);
    expect(isValidUpdateStatusPayload({ status: "bogus" })).toBe(false);
    expect(
      isValidUpdateStatusPayload({
        installedVersion: "1.2.0",
        status: "available",
        channel: "latest",
        pinned: "no",
      }),
    ).toBe(false);
  });

  it("sanitizes release URLs to http/https only", () => {
    expect(sanitizeReleaseUrl("https://github.com/example/illuc/releases/tag/v1.3.0")).toBe(
      "https://github.com/example/illuc/releases/tag/v1.3.0",
    );
    expect(sanitizeReleaseUrl("http://127.0.0.1:8080/releases")).toBe(
      "http://127.0.0.1:8080/releases",
    );
    expect(sanitizeReleaseUrl("javascript:alert(1)")).toBeNull();
    expect(sanitizeReleaseUrl("not a url")).toBeNull();
    expect(sanitizeReleaseUrl(null)).toBeNull();
  });

  it("keeps the exact literal docker compose update command", () => {
    expect(UPDATE_COMMAND).toBe("docker compose pull && docker compose up -d");
  });
});
