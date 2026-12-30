import { AlertIcon,ArrowLeftIcon,RefreshIcon } from "../../components/Icons";
import {
  btnClass,
  dialogActionsClass,
  emptyJournalCardClass,
  emptyJournalCopyClass,
  emptyJournalTitleClass,
} from "../../components/uiClasses";
import type { FetchTripSnapshot } from "./types";

interface TripWorkspaceFallbackProps {
  loading: boolean;
  notFound: boolean;
  loadError: string | null;
  onBack: () => void;
  fetchSnapshot: FetchTripSnapshot;
}

export function TripWorkspaceFallback({
  loading,
  notFound,
  loadError,
  onBack,
  fetchSnapshot,
}: TripWorkspaceFallbackProps) {
  return (
    <>
      {loading ? (
        <section
          className="min-h-0 flex-1 bg-surface-subtle"
          role="status"
          aria-busy="true"
          aria-label="Loading trip"
        >
          <div
            className="absolute top-[var(--plan-content-top,0px)] bottom-6 left-[var(--plan-gutter,0px)] w-[min(524px,calc(100%-48px))] overflow-hidden rounded-[var(--plan-panel-radius,24px)] bg-surface p-6"
            aria-hidden="true"
          >
            <div className="mb-7 flex gap-2">
              {[0, 1, 2, 3, 4, 5].map((index) => (
                <span
                  className="block h-[68px] max-w-full flex-1 rounded-2xl bg-surface-subtle"
                  key={index}
                />
              ))}
            </div>
            <span className="mb-[9px] block h-[22px] w-[200px] max-w-full rounded-lg bg-surface-subtle" />
            <span className="mb-6 block h-3.5 w-32 max-w-full rounded-lg bg-surface-subtle" />
            {[0, 1, 2, 3, 4].map((index) => (
              <div
                className="mb-9 grid grid-cols-[32px_48px_minmax(0,160px)] items-center gap-3"
                key={index}
              >
                <span className="block h-[15px] max-w-full rounded-lg bg-surface-subtle first:h-8 first:rounded-full" />
                <span className="block h-[15px] max-w-full rounded-lg bg-surface-subtle first:h-8 first:rounded-full" />
                <span className="block h-[15px] max-w-full rounded-lg bg-surface-subtle first:h-8 first:rounded-full" />
              </div>
            ))}
          </div>
        </section>
      ) : notFound ? (
        <div className="w-full mx-auto px-[var(--gutter)] flex max-w-[1040px] flex-col gap-5 pt-5 pb-10">
          <section className={emptyJournalCardClass}>
            <h1 className={emptyJournalTitleClass}>Trip not found</h1>
            <p className={emptyJournalCopyClass}>
              This trip may have been deleted on another device, or the link is
              no longer valid.
            </p>
            <button type="button" className={btnClass("primary")} onClick={onBack}>
              <ArrowLeftIcon size={18} />
              <span>Back to trips</span>
            </button>
          </section>
        </div>
      ) : loadError ? (
        <div className="w-full mx-auto px-[var(--gutter)] flex max-w-[1040px] flex-col gap-5 pt-5 pb-10">
          <section className={emptyJournalCardClass}>
            <AlertIcon size={36} />
            <h1 className={emptyJournalTitleClass}>Could not load trip</h1>
            <p className={emptyJournalCopyClass}>{loadError}</p>
            <div className={dialogActionsClass}>
              <button
                type="button"
                className={btnClass("secondary")}
                onClick={onBack}
              >
                Back to trips
              </button>
              <button
                type="button"
                className={btnClass("primary")}
                onClick={() => void fetchSnapshot({ force: true })}
              >
                <RefreshIcon size={16} />
                <span>Try again</span>
              </button>
            </div>
          </section>
        </div>
      ) : null}
    </>
  );
}
