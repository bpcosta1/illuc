import type { Dispatch,SetStateAction } from "react";
import type { TripSnapshot } from "../../api/types";
import { ArrowLeftIcon,ChevronDownIcon } from "../../components/Icons";
import { floatingSurfaceClasses,headerIconClasses } from "./headerClasses";

interface TripHeaderIdentityProps {
  navigateWithUnsavedGuard: (action: () => void) => void;
  onBack: () => void;
  snapshot: TripSnapshot | null;
  setShowDetails: Dispatch<SetStateAction<boolean>>;
  floatingHeader: boolean;
  tripDates: string | null;
  loading: boolean;
}

export function TripHeaderIdentity({
  navigateWithUnsavedGuard,
  onBack,
  snapshot,
  setShowDetails,
  floatingHeader,
  tripDates,
  loading,
}: TripHeaderIdentityProps) {
  return (
    <>
      {/* Compact Top Navigation Bar */}

      <div
        className={`flex min-w-0 items-center gap-2.5 ${floatingHeader ? `${floatingSurfaceClasses} [@media(max-width:959px)]:min-h-12 [@media(max-width:959px)]:gap-2 [@media(max-width:959px)]:[grid-area:1/1] min-[960px]:col-start-1 min-[960px]:max-w-full min-[960px]:justify-self-start min-[960px]:py-2 min-[960px]:pr-[18px] min-[960px]:pl-2` : "[@media(max-width:900px)]:col-start-1 [@media(max-width:900px)]:row-start-1"}`}
      >
        <a
          href="/"
          className={`${headerIconClasses(floatingHeader)} flex-none no-underline`}
          aria-label="Back to trips"
          title="Back to trips"
          onClick={(event) => {
            if (
              event.button === 0 &&
              !event.ctrlKey &&
              !event.metaKey &&
              !event.shiftKey &&
              !event.altKey
            ) {
              event.preventDefault();
              navigateWithUnsavedGuard(onBack);
            }
          }}
        >
          <ArrowLeftIcon size={18} />
        </a>
        {snapshot && (
          <div className="flex min-w-0 flex-1 flex-col gap-0.5 min-[1240px]:flex-auto">
            <h1
              id="trip-heading"
              className={`m-0 min-w-0 font-bold tracking-[-0.03em] text-text-primary [overflow-wrap:anywhere] ${floatingHeader ? "text-[1.375rem] leading-[1.1] [@media(max-width:480px)]:text-[1.125rem]" : "text-[1.0625rem] leading-tight [@media(max-width:520px)]:text-[1rem]"}`}
            >
              <button
                type="button"
                className={`max-w-full cursor-pointer border-0 bg-transparent text-left whitespace-nowrap text-text-primary [font:inherit] focus-visible:outline-2 focus-visible:outline-solid focus-visible:outline-action focus-visible:outline-offset-2 ${floatingHeader ? "m-0 flex min-h-7 items-center gap-2 rounded-[6px] p-0 [&>span]:truncate [&>svg]:flex-none [&:hover]:underline [&:hover]:underline-offset-[3px]" : "-ml-2.5 inline-block min-h-12 truncate rounded-[12px] px-2.5 py-2 [&:hover]:bg-surface-subtle"}`}
                title="Trip details"
                onClick={() => setShowDetails(true)}
              >
                <span>{snapshot.trip.title}</span>
                {floatingHeader && <ChevronDownIcon size={16} />}
              </button>
            </h1>
            {floatingHeader && (
              <span className="truncate text-[0.8125rem] leading-tight text-text-secondary [@media(max-width:959px)]:text-[0.75rem] [@media(max-width:360px)]:text-[0.6875rem]">
                {tripDates}
              </span>
            )}
          </div>
        )}
        {loading && !snapshot && (
          <div className="grid w-[98px] gap-[5px]" aria-hidden="true">
            <span className="block h-[15px] max-w-full rounded-lg bg-surface-subtle" />
            <span className="block h-2.5 w-[72%] max-w-full rounded-lg bg-surface-subtle" />
          </div>
        )}
      </div>
    </>
  );
}
