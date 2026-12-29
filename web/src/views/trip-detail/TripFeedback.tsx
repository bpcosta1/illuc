import type { TripSnapshot } from "../../api/types";
import { AlertIcon,RefreshIcon,WifiOffIcon } from "../../components/Icons";
import {
  btnClass,
  btnLinkClass,
  conflictCardActionsClass,
  conflictCardClass,
  conflictCardCopyClass,
  conflictCardHeaderClass,
  conflictCardTitleClass,
  containerClass,
  inlineBannerClass,
} from "../../components/uiClasses";
import type { FetchTripSnapshot } from "./types";

interface TripFeedbackProps {
  hasFeedback: boolean;
  isPlanMode: boolean;
  online: boolean;
  conflictNotice: string | null;
  fetchSnapshot: FetchTripSnapshot;
  refreshing: boolean;
  actionError: string | null;
  mapWriteError: string | undefined;
  mapConflict: boolean;
  reloadMapChanges: () => Promise<TripSnapshot | null>;
  statusMessage: string | null;
}

export function TripFeedback({
  hasFeedback,
  isPlanMode,
  online,
  conflictNotice,
  fetchSnapshot,
  refreshing,
  actionError,
  mapWriteError,
  mapConflict,
  reloadMapChanges,
  statusMessage,
}: TripFeedbackProps) {
  return (
    <>
      {hasFeedback && (
        <div
          className={`flex flex-col gap-2 ${isPlanMode ? "pointer-events-none z-15 [&>*]:pointer-events-auto [&>*]:shadow-dialog [&>[role=status]]:pointer-events-none [@media(max-width:959px)]:relative [@media(max-width:959px)]:px-[var(--plan-gutter)] [@media(max-width:959px)]:py-1 [@media(max-width:959px)]:[&>*]:shadow-none min-[960px]:absolute min-[960px]:top-[calc(var(--plan-content-top)+64px)] min-[960px]:left-1/2 min-[960px]:w-[min(520px,calc(100%-24px))] min-[960px]:-translate-x-1/2 min-[960px]:[&:has(>.inline-banner--info:only-child)]:w-fit min-[960px]:[&:has(>.inline-banner--info:only-child)]:max-w-[min(520px,85%)]" : `${containerClass} pt-3`}`}
          aria-live="polite"
        >
          {!online && (
            <div
              className={inlineBannerClass("connection")}
              role="status"
            >
              <WifiOffIcon size={18} />
              <span>
                You are offline. Changes cannot be saved until you reconnect.
              </span>
            </div>
          )}

          {conflictNotice && (
            <div className={conflictCardClass} role="alert">
              <div className={conflictCardHeaderClass}>
                <AlertIcon size={20} />
                <div>
                  <h2 className={conflictCardTitleClass}>
                    Itinerary updated on another device
                  </h2>
                  <p className={conflictCardCopyClass}>{conflictNotice}</p>
                </div>
              </div>
              <div className={conflictCardActionsClass}>
                <button
                  type="button"
                  className={btnClass("primary")}
                  onClick={() => void fetchSnapshot({ force: true })}
                  disabled={refreshing}
                >
                  <RefreshIcon size={16} />
                  <span>
                    {refreshing ? "Reloading..." : "Reload latest itinerary"}
                  </span>
                </button>
              </div>
            </div>
          )}

          {actionError && (
            <div className={inlineBannerClass("error")} role="alert">
              <AlertIcon size={18} />
              <span>{actionError}</span>
            </div>
          )}

          {mapWriteError && (
            <div className={inlineBannerClass("error")} role="alert">
              <span>{mapWriteError}</span>
              {mapConflict && (
                <button
                  className={btnLinkClass()}
                  type="button"
                  disabled={refreshing}
                  onClick={() => void reloadMapChanges()}
                >
                  Reload trip
                </button>
              )}
            </div>
          )}

          {statusMessage && (
            <div className={inlineBannerClass("info")} role="status">
              <span>{statusMessage}</span>
            </div>
          )}
        </div>
      )}
    </>
  );
}
