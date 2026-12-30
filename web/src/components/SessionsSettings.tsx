import { useEffect, useState } from "react";
import { isApiError } from "../api/client";
import type { SessionInfo } from "../api/types";
import { useAuth } from "../lib/auth";
import { formatRelativeTimestamp } from "../lib/dates";
import { isMobileDeviceName } from "../lib/settingsHelpers";
import { AlertIcon, CheckIcon, MonitorIcon, SmartphoneIcon } from "./Icons";
import {
  settingsCardClass,
  settingsChipClass,
  settingsListCardClass,
  settingsRowClass,
  settingsRowDescriptionClass,
  settingsRowTitleClass,
  settingsSymbolClass,
} from "./settingsClasses";
import { btnClass, inlineBannerClass, mutedCopyClass } from "./uiClasses";

interface SessionsSettingsProps {
  initialSessions?: SessionInfo[] | null;
  onSessionsChange?: (sessions: SessionInfo[]) => void;
}

export function SessionsSettings({
  initialSessions,
  onSessionsChange,
}: SessionsSettingsProps) {
  const { api } = useAuth();
  const [sessions, setSessions] = useState<SessionInfo[]>(() => initialSessions ?? []);
  const [loading, setLoading] = useState(() => !initialSessions);
  const [error, setError] = useState<string | null>(null);
  const [statusMessage, setStatusMessage] = useState<string | null>(null);
  const [confirmId, setConfirmId] = useState<string | null>(null);
  const [busyId, setBusyId] = useState<string | null>(null);

  useEffect(() => {
    let cancelled = false;
    api
      .listSessions()
      .then((response) => {
        if (!cancelled) {
          setSessions(response.sessions);
          onSessionsChange?.(response.sessions);
          setError(null);
          setLoading(false);
        }
      })
      .catch((err: unknown) => {
        if (!cancelled) {
          setError(isApiError(err) ? err.message : "Could not load active sessions.");
          setLoading(false);
        }
      });
    return () => {
      cancelled = true;
    };
  }, [api, onSessionsChange]);

  const handleRevoke = async (target: SessionInfo) => {
    setBusyId(target.sessionId);
    setError(null);
    setStatusMessage(null);
    try {
      await api.revokeSession(target.sessionId);
      const next = sessions.filter((item) => item.sessionId !== target.sessionId);
      setSessions(next);
      onSessionsChange?.(next);
      setConfirmId(null);
      setStatusMessage(`Signed out ${target.deviceName || "unnamed device"}.`);
    } catch (err) {
      setError(isApiError(err) ? err.message : "Could not revoke session.");
    } finally {
      setBusyId(null);
    }
  };

  const hasMobile = sessions.some((item) => isMobileDeviceName(item.deviceName));
  const onlyMobile = sessions.length > 0 && sessions.every((item) => isMobileDeviceName(item.deviceName));
  const showPairedArt = !onlyMobile && (sessions.length > 1 || hasMobile);

  const summaryTitle =
    loading && sessions.length === 0
      ? "Checking active sessions..."
      : `${sessions.length} ${sessions.length === 1 ? "active session" : "active sessions"}`;

  const summaryCopy = (() => {
    if (loading && sessions.length === 0) {
      return "Review active sessions and sign out other devices.";
    }
    if (sessions.length === 0) {
      return "No active sessions found.";
    }
    if (sessions.length === 1) {
      return "Only this device is currently signed in.";
    }
    const preview = sessions
      .map((item) => item.deviceName || "Unnamed device")
      .slice(0, 3)
      .join(" · ");
    return sessions.length > 3 ? `${preview} · +${sessions.length - 3} more` : preview;
  })();

  return (
    <div className="flex flex-col gap-5">
      <section className={`${settingsCardClass} flex items-center gap-5 flex-wrap [@media_(max-width:_760px)]:gap-3.5`} aria-label="Active sessions summary">
        <span className="flex items-end h-12 flex-none text-text-primary [&_svg:first-child]:w-12.5 [&_svg:first-child]:h-12.5
                [&_svg:first-child]:stroke-[1.35] [&_svg+svg]:w-8 [&_svg+svg]:h-9.5 [&_svg+svg]:ml-[-13px]
                [&_svg+svg]:bg-surface [&_svg+svg]:rounded-[6px] [&_svg+svg]:stroke-[1.45]" aria-hidden="true">
          {onlyMobile ? (
            <SmartphoneIcon />
          ) : (
            <>
              <MonitorIcon />
              {showPairedArt && <SmartphoneIcon />}
            </>
          )}
        </span>
        <div className="flex-1 min-w-45">
          <h3 className="m-0 text-[1.3125rem] font-[660] tracking-[-0.038em] leading-[1.22] wrap-anywhere">{summaryTitle}</h3>
          <p className="mx-0 mt-1 mb-0 text-[0.875rem] text-text-secondary leading-[1.48] wrap-anywhere">{summaryCopy}</p>
        </div>
      </section>

      {error && (
        <div className={inlineBannerClass("error")} role="alert">
          <AlertIcon size={18} />
          <span>{error}</span>
        </div>
      )}

      {statusMessage && (
        <div className={inlineBannerClass("info")} role="status">
          <CheckIcon size={18} />
          <span>{statusMessage}</span>
        </div>
      )}

      {loading && sessions.length === 0 ? (
        <section className={settingsCardClass}>
          <p className={mutedCopyClass}>Loading active sessions...</p>
        </section>
      ) : sessions.length === 0 ? (
        <section className={settingsCardClass}>
          <p className={mutedCopyClass}>No active sessions found.</p>
        </section>
      ) : (
        <section className={settingsListCardClass} aria-label="Signed-in devices">
          <ul className="list-none m-0 p-0 [&>li+li]:border-t [&>li+li]:[border-top-style:solid] [&>li+li]:border-t-divider">
            {sessions.map((item) => {
              const mobile = isMobileDeviceName(item.deviceName);
              const confirming = confirmId === item.sessionId;
              const isBusy = busyId === item.sessionId;
              const deviceLabel = item.deviceName || "Unnamed device";

              return (
                <li key={item.sessionId} className={settingsRowClass}>
                  <span className={settingsSymbolClass} aria-hidden="true">
                    {mobile ? <SmartphoneIcon size={20} /> : <MonitorIcon size={20} />}
                  </span>

                  <div className="block flex-1 min-w-0 [@media_(max-width:_760px)]:min-w-35">
                    <h4 className={settingsRowTitleClass}>{deviceLabel}</h4>
                    <p className={`${settingsRowDescriptionClass} tabular-nums`}>
                      {confirming
                        ? "Sign out this device?"
                        : `Last active ${formatRelativeTimestamp(item.lastUsedAt)} · Expires ${formatRelativeTimestamp(item.expiresAt)}`}
                    </p>
                  </div>

                  <div className="flex items-center gap-2 flex-wrap shrink-0">
                    {item.current ? (
                      <span className={settingsChipClass}>This device</span>
                    ) : confirming ? (
                      <>
                        <button
                          type="button"
                          className={btnClass("primary", { compact: true })}
                          onClick={() => void handleRevoke(item)}
                          disabled={isBusy}
                        >
                          {isBusy ? "Revoking..." : "Confirm"}
                        </button>
                        <button
                          type="button"
                          className="inline-flex items-center justify-center gap-1.5 min-h-11 px-2.5 py-0 border-0
                            rounded-pill bg-transparent text-text-secondary text-[0.875rem] font-[560]
                            [transition:color_var(--transition-fast),background-color_var(--transition-fast)]
                            enabled:[&:hover]:text-text-primary enabled:[&:hover]:bg-surface-subtle
                            disabled:opacity-[0.55] disabled:cursor-not-allowed"
                          onClick={() => setConfirmId(null)}
                          disabled={isBusy}
                        >
                          Cancel
                        </button>
                      </>
                    ) : (
                      <button
                        type="button"
                        className={btnClass("secondary", { compact: true })}
                        onClick={() => {
                          setConfirmId(item.sessionId);
                          setError(null);
                          setStatusMessage(null);
                        }}
                        aria-label={`Revoke session for ${item.deviceName || "unnamed device"}`}
                      >
                        Revoke
                      </button>
                    )}
                  </div>
                </li>
              );
            })}
          </ul>
        </section>
      )}
    </div>
  );
}
