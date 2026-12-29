import { AlertIcon, RefreshIcon } from "../Icons";
import type { StopConflictState } from "./types";

interface StopConflictNoticeProps {
  conflict: StopConflictState | null;
  baseRevision: number;
  handleReloadKeepDraft: () => Promise<void>;
  reloading: boolean;
  handleDiscardAndReload: () => Promise<void>;
}

export function StopConflictNotice({
  conflict,
  baseRevision,
  handleReloadKeepDraft,
  reloading,
  handleDiscardAndReload,
}: StopConflictNoticeProps) {
  return (
    <>
      {conflict && (
        <div className="conflict-card" role="alert">
          <div className="conflict-card-header">
            <AlertIcon size={20} />
            <div>
              <h3 className="conflict-card-title">
                Itinerary changed on another device
              </h3>
              <p className="conflict-card-copy">
                {conflict.reloadedSnapshot
                  ? conflict.deletedOnServer
                    ? `Loaded rev ${conflict.reloadedSnapshot.trip.revision}. This stop was removed on another device, so saving will add your draft back as a new stop.`
                    : `Loaded rev ${conflict.reloadedSnapshot.trip.revision}. Compare the latest stop below. Saving reapplies your changed fields and booking links.`
                  : `Your edit targeted rev ${conflict.expectedRevision ?? baseRevision}${
                      conflict.currentRevision
                        ? `, while the server is now at rev ${conflict.currentRevision}`
                        : ""
                    }. Your stop draft is untouched.`}
              </p>
            </div>
          </div>

          {conflict.serverStop && (
            <div className="conflict-server-summary">
              <p className="conflict-summary-label">
                Latest saved stop on server
              </p>
              <p className="conflict-summary-value">
                <strong>{conflict.serverStop.title}</strong> · Day{" "}
                {conflict.serverStop.dayDate}
                {conflict.serverStop.location
                  ? ` · ${conflict.serverStop.location.name}`
                  : ""}
              </p>
              {conflict.serverStop.notes && (
                <p className="conflict-summary-note">
                  {conflict.serverStop.notes}
                </p>
              )}
            </div>
          )}

          <div className="conflict-card-actions">
            {!conflict.reloadedSnapshot && (
              <button
                type="button"
                className="btn btn-primary"
                onClick={() => void handleReloadKeepDraft()}
                disabled={reloading}
              >
                <RefreshIcon size={16} />
                <span>
                  {reloading ? "Reloading..." : "Reload latest & keep my draft"}
                </span>
              </button>
            )}
            <button
              type="button"
              className="btn btn-secondary"
              onClick={() => void handleDiscardAndReload()}
              disabled={reloading}
            >
              Discard draft &amp; load latest
            </button>
          </div>
        </div>
      )}
    </>
  );
}
