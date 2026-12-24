import { useEffect, useState } from "react";
import { isApiError } from "../api/client";
import type { SessionInfo } from "../api/types";
import { useAuth } from "../lib/auth";
import { formatRelativeTimestamp } from "../lib/dates";
import { isMobileDeviceName } from "../lib/settingsHelpers";
import { AlertIcon, CheckIcon, MonitorIcon, SmartphoneIcon } from "./Icons";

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
    <div className="settings-content">
      <section className="settings-card settings-summary-card" aria-label="Active sessions summary">
        <span className="settings-art settings-art--devices" aria-hidden="true">
          {onlyMobile ? (
            <SmartphoneIcon />
          ) : (
            <>
              <MonitorIcon />
              {showPairedArt && <SmartphoneIcon />}
            </>
          )}
        </span>
        <div className="settings-summary-copy">
          <h3>{summaryTitle}</h3>
          <p>{summaryCopy}</p>
        </div>
      </section>

      {error && (
        <div className="inline-banner inline-banner--error" role="alert">
          <AlertIcon size={18} />
          <span>{error}</span>
        </div>
      )}

      {statusMessage && (
        <div className="inline-banner inline-banner--info" role="status">
          <CheckIcon size={18} />
          <span>{statusMessage}</span>
        </div>
      )}

      {loading && sessions.length === 0 ? (
        <section className="settings-card">
          <p className="muted-copy">Loading active sessions...</p>
        </section>
      ) : sessions.length === 0 ? (
        <section className="settings-card">
          <p className="muted-copy">No active sessions found.</p>
        </section>
      ) : (
        <section className="settings-card settings-card--list" aria-label="Signed-in devices">
          <ul className="settings-list">
            {sessions.map((item) => {
              const mobile = isMobileDeviceName(item.deviceName);
              const confirming = confirmId === item.sessionId;
              const isBusy = busyId === item.sessionId;
              const deviceLabel = item.deviceName || "Unnamed device";

              return (
                <li key={item.sessionId} className="settings-row">
                  <span className="settings-symbol" aria-hidden="true">
                    {mobile ? <SmartphoneIcon size={20} /> : <MonitorIcon size={20} />}
                  </span>

                  <div className="settings-row-body">
                    <h4 className="settings-row-title">{deviceLabel}</h4>
                    <p className="settings-row-desc tabular">
                      {confirming
                        ? "Sign out this device?"
                        : `Last active ${formatRelativeTimestamp(item.lastUsedAt)} · Expires ${formatRelativeTimestamp(item.expiresAt)}`}
                    </p>
                  </div>

                  <div className="settings-row-trailing">
                    {item.current ? (
                      <span className="settings-chip">This device</span>
                    ) : confirming ? (
                      <>
                        <button
                          type="button"
                          className="btn btn-primary btn-compact"
                          onClick={() => void handleRevoke(item)}
                          disabled={isBusy}
                        >
                          {isBusy ? "Revoking..." : "Confirm"}
                        </button>
                        <button
                          type="button"
                          className="settings-text-btn"
                          onClick={() => setConfirmId(null)}
                          disabled={isBusy}
                        >
                          Cancel
                        </button>
                      </>
                    ) : (
                      <button
                        type="button"
                        className="btn btn-secondary btn-compact"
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
