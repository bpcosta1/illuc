import { useCallback, useEffect, useState } from "react";
import { isApiError } from "../api/client";
import type { SessionInfo } from "../api/types";
import { useAuth } from "../lib/auth";
import { formatRelativeTimestamp } from "../lib/dates";
import { AlertIcon, DevicesIcon, LogOutIcon, RefreshIcon, TrashIcon } from "./Icons";
import { Modal } from "./Modal";

interface SessionsDialogProps {
  onClose: () => void;
}

export function SessionsDialog({ onClose }: SessionsDialogProps) {
  const { api, signOut, serverInfo } = useAuth();
  const [sessions, setSessions] = useState<SessionInfo[]>([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const [busyId, setBusyId] = useState<string | null>(null);
  const [signingOut, setSigningOut] = useState(false);

  const loadSessions = useCallback(async () => {
    setLoading(true);
    setError(null);
    try {
      const response = await api.listSessions();
      setSessions(response.sessions);
    } catch (err) {
      setError(isApiError(err) ? err.message : "Could not load active sessions.");
    } finally {
      setLoading(false);
    }
  }, [api]);

  useEffect(() => {
    let cancelled = false;
    api
      .listSessions()
      .then((response) => {
        if (!cancelled) {
          setSessions(response.sessions);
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
  }, [api]);

  const handleRevoke = async (sessionId: string, isCurrent: boolean) => {
    setBusyId(sessionId);
    setError(null);
    try {
      if (isCurrent) {
        await signOut();
        onClose();
        return;
      }
      await api.revokeSession(sessionId);
      setSessions((prev) => prev.filter((item) => item.sessionId !== sessionId));
    } catch (err) {
      setError(isApiError(err) ? err.message : "Could not revoke session.");
    } finally {
      setBusyId(null);
    }
  };

  const handleSignOut = async () => {
    setSigningOut(true);
    await signOut();
    onClose();
  };

  return (
    <Modal
      title="Devices & sessions"
      subtitle={
        serverInfo
          ? `${serverInfo.name} ${serverInfo.version} - single-household instance`
          : "Active bearer sessions on this Illuc instance"
      }
      onClose={onClose}
      size="medium"
      footer={
        <div className="dialog-actions dialog-actions--spread">
          <button
            type="button"
            className="btn btn-secondary"
            onClick={() => void loadSessions()}
            disabled={loading}
          >
            <RefreshIcon size={16} />
            <span>Refresh</span>
          </button>
          <div className="dialog-actions">
            <button type="button" className="btn btn-secondary" onClick={onClose}>
              Done
            </button>
            <button
              type="button"
              className="btn btn-danger"
              onClick={() => void handleSignOut()}
              disabled={signingOut}
            >
              <LogOutIcon size={16} />
              <span>{signingOut ? "Signing out..." : "Sign out"}</span>
            </button>
          </div>
        </div>
      }
    >
      {error && (
        <div className="inline-banner inline-banner--error" role="alert">
          <AlertIcon size={18} />
          <span>{error}</span>
        </div>
      )}

      {loading ? (
        <p className="muted-copy">Loading active sessions...</p>
      ) : sessions.length === 0 ? (
        <p className="muted-copy">No active sessions found.</p>
      ) : (
        <ul className="session-list">
          {sessions.map((item) => (
            <li key={item.sessionId} className="session-row">
              <div className="session-row-main">
                <div className="session-row-title">
                  <DevicesIcon size={18} />
                  <span>{item.deviceName || "Unnamed device"}</span>
                  {item.current && <span className="pill pill--selected">This device</span>}
                </div>
                <p className="session-row-meta tabular">
                  Last active {formatRelativeTimestamp(item.lastUsedAt)} · Expires{" "}
                  {formatRelativeTimestamp(item.expiresAt)}
                </p>
              </div>
              {!item.current && (
                <button
                  type="button"
                  className="btn btn-ghost-danger"
                  onClick={() => void handleRevoke(item.sessionId, false)}
                  disabled={busyId === item.sessionId}
                  aria-label={`Revoke session for ${item.deviceName || "unnamed device"}`}
                >
                  <TrashIcon size={16} />
                  <span>{busyId === item.sessionId ? "Revoking..." : "Revoke"}</span>
                </button>
              )}
            </li>
          ))}
        </ul>
      )}
    </Modal>
  );
}
