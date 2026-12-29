import { AlertIcon, RefreshIcon } from "../Icons";
import {
  btnClass,
  conflictCardActionsClass,
  conflictCardClass,
  conflictCardCopyClass,
  conflictCardHeaderClass,
  conflictCardTitleClass,
  conflictServerSummaryClass,
  conflictSummaryLabelClass,
  conflictSummaryNoteClass,
  conflictSummaryValueClass,
} from "../uiClasses";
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
        <div className={conflictCardClass} role="alert">
          <div className={conflictCardHeaderClass}>
            <AlertIcon size={20} />
            <div>
              <h3 className={conflictCardTitleClass}>
                Itinerary changed on another device
              </h3>
              <p className={conflictCardCopyClass}>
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
            <div className={conflictServerSummaryClass}>
              <p className={conflictSummaryLabelClass}>
                Latest saved stop on server
              </p>
              <p className={conflictSummaryValueClass}>
                <strong>{conflict.serverStop.title}</strong> · Day{" "}
                {conflict.serverStop.dayDate}
                {conflict.serverStop.location
                  ? ` · ${conflict.serverStop.location.name}`
                  : ""}
              </p>
              {conflict.serverStop.notes && (
                <p className={conflictSummaryNoteClass}>
                  {conflict.serverStop.notes}
                </p>
              )}
            </div>
          )}

          <div className={conflictCardActionsClass}>
            {!conflict.reloadedSnapshot && (
              <button
                type="button"
                className={btnClass("primary")}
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
              className={btnClass("secondary")}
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
