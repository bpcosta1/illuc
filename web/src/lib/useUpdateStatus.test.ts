import { act, renderHook } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";
import type { IllucApiClient } from "../api/client";
import type { UpdateStatus } from "../api/types";
import { useUpdateStatus } from "./useUpdateStatus";

function createMockClient(getUpdateStatus: () => Promise<UpdateStatus>): IllucApiClient {
  return { getUpdateStatus } as unknown as IllucApiClient;
}

function setVisibilityState(state: DocumentVisibilityState) {
  Object.defineProperty(document, "visibilityState", {
    configurable: true,
    value: state,
  });
}

describe("useUpdateStatus", () => {
  afterEach(() => {
    vi.useRealTimers();
    setVisibilityState("visible");
  });

  it("refreshes periodically while open and clears notice when upgraded to current", async () => {
    vi.useFakeTimers();
    let callCount = 0;
    const getUpdateStatus = vi.fn(async (): Promise<UpdateStatus> => {
      callCount += 1;
      if (callCount === 1) {
        return {
          installedVersion: "1.2.0",
          latestVersion: "1.3.0",
          status: "available",
          channel: "latest",
          pinned: false,
        };
      }
      return {
        installedVersion: "1.3.0",
        latestVersion: "1.3.0",
        status: "current",
        channel: "latest",
        pinned: false,
      };
    });

    const api = createMockClient(getUpdateStatus);
    const { result } = renderHook(() =>
      useUpdateStatus({
        api,
        online: true,
        pollIntervalMs: 30_000,
        minRefreshGapMs: 5_000,
      }),
    );

    await act(async () => {
      await Promise.resolve();
    });
    expect(getUpdateStatus).toHaveBeenCalledTimes(1);
    expect(result.current?.status).toBe("available");

    await act(async () => {
      await vi.advanceTimersByTimeAsync(30_000);
    });
    expect(getUpdateStatus).toHaveBeenCalledTimes(2);
    expect(result.current?.status).toBe("current");
  });

  it("throttles refresh on return and refreshes once the throttle window passes", async () => {
    vi.useFakeTimers();
    const getUpdateStatus = vi.fn(async (): Promise<UpdateStatus> => ({
      installedVersion: "1.2.0",
      latestVersion: "1.3.0",
      status: "available",
      channel: "1",
      pinned: false,
    }));

    const api = createMockClient(getUpdateStatus);
    renderHook(() =>
      useUpdateStatus({
        api,
        online: true,
        pollIntervalMs: 600_000,
        minRefreshGapMs: 60_000,
      }),
    );

    await act(async () => {
      await Promise.resolve();
    });
    expect(getUpdateStatus).toHaveBeenCalledTimes(1);

    // Rapid focus / visibility return within throttle window should NOT refetch.
    await act(async () => {
      await vi.advanceTimersByTimeAsync(20_000);
      window.dispatchEvent(new Event("focus"));
      document.dispatchEvent(new Event("visibilitychange"));
      await Promise.resolve();
    });
    expect(getUpdateStatus).toHaveBeenCalledTimes(1);

    // After throttle window passes, returning to the tab refreshes once.
    await act(async () => {
      await vi.advanceTimersByTimeAsync(45_000);
      setVisibilityState("visible");
      document.dispatchEvent(new Event("visibilitychange"));
      await Promise.resolve();
    });
    expect(getUpdateStatus).toHaveBeenCalledTimes(2);
  });

  it("retries sooner while backend status is checking", async () => {
    vi.useFakeTimers();
    let callCount = 0;
    const getUpdateStatus = vi.fn(async (): Promise<UpdateStatus> => {
      callCount += 1;
      if (callCount === 1) {
        return {
          installedVersion: "1.2.0",
          status: "checking",
          channel: "latest",
          pinned: false,
        };
      }
      return {
        installedVersion: "1.2.0",
        latestVersion: "1.3.0",
        status: "available",
        channel: "latest",
        pinned: false,
      };
    });

    const api = createMockClient(getUpdateStatus);
    const { result } = renderHook(() =>
      useUpdateStatus({
        api,
        online: true,
        pollIntervalMs: 900_000,
        checkingRetryMs: 10_000,
        minRefreshGapMs: 60_000,
      }),
    );

    await act(async () => {
      await Promise.resolve();
    });
    expect(result.current?.status).toBe("checking");

    await act(async () => {
      await vi.advanceTimersByTimeAsync(10_000);
    });
    expect(getUpdateStatus).toHaveBeenCalledTimes(2);
    expect(result.current?.status).toBe("available");
  });

  it("skips fetches and hides notices while offline, then fetches on reconnect", async () => {
    vi.useFakeTimers();
    const getUpdateStatus = vi.fn(async (): Promise<UpdateStatus> => ({
      installedVersion: "1.2.0",
      latestVersion: "1.3.0",
      status: "available",
      channel: "latest",
      pinned: false,
    }));

    const api = createMockClient(getUpdateStatus);
    const { result, rerender } = renderHook(
      ({ online }) =>
        useUpdateStatus({
          api,
          online,
          pollIntervalMs: 600_000,
          minRefreshGapMs: 60_000,
        }),
      { initialProps: { online: false } },
    );

    await act(async () => {
      await Promise.resolve();
    });
    expect(getUpdateStatus).not.toHaveBeenCalled();
    expect(result.current).toBeNull();

    rerender({ online: true });
    await act(async () => {
      await Promise.resolve();
    });
    expect(getUpdateStatus).toHaveBeenCalledTimes(1);
    expect(result.current?.status).toBe("available");

    rerender({ online: false });
    expect(result.current).toBeNull();
  });

  it("swallows request errors silently without showing a false alarm", async () => {
    vi.useFakeTimers();
    const getUpdateStatus = vi.fn(async (): Promise<UpdateStatus> => {
      throw new Error("500 Internal Server Error");
    });

    const api = createMockClient(getUpdateStatus);
    const { result } = renderHook(() =>
      useUpdateStatus({
        api,
        online: true,
        pollIntervalMs: 600_000,
        minRefreshGapMs: 60_000,
      }),
    );

    await act(async () => {
      await Promise.resolve();
    });
    expect(getUpdateStatus).toHaveBeenCalledTimes(1);
    expect(result.current).toBeNull();
  });
});
