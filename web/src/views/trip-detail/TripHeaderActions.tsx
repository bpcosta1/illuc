import type { Dispatch,SetStateAction } from "react";
import type { TripSnapshot } from "../../api/types";
import { SettingsIcon,WifiOffIcon } from "../../components/Icons";
import { TripMembersPopover } from "../../components/trip/TripMembersPopover";
import { floatingSurfaceClasses,headerIconClasses } from "./headerClasses";
import type { FetchTripSnapshot } from "./types";

interface TripHeaderActionsProps {
  online: boolean;
  snapshot: TripSnapshot | null;
  tripId: string;
  floatingHeader: boolean;
  showShare: boolean;
  setShowTripSettings: Dispatch<SetStateAction<boolean>>;
  setShowShare: Dispatch<SetStateAction<boolean>>;
  fetchSnapshot: FetchTripSnapshot;
  onBack: () => void;
}

export function TripHeaderActions({
  online,
  snapshot,
  tripId,
  floatingHeader,
  showShare,
  setShowTripSettings,
  setShowShare,
  fetchSnapshot,
  onBack,
}: TripHeaderActionsProps) {
  return (
    <>
      <div
        className={`flex flex-none items-center justify-end gap-2 min-[1240px]:order-3 [&_.btn]:min-h-11 [&_.btn]:min-w-11 [&_.btn]:rounded-[12px] [&_.btn]:px-[11px] [@media(max-width:720px)]:[&_.btn]:min-h-9 [@media(max-width:720px)]:[&_.btn]:min-w-9 [@media(max-width:720px)]:[&_.btn]:rounded-[10px] [@media(max-width:720px)]:[&_.btn]:px-[9px] ${floatingHeader ? `${floatingSurfaceClasses} m-0 [@media(max-width:959px)]:min-h-12 [@media(max-width:959px)]:gap-1 [@media(max-width:959px)]:[grid-area:1/2] min-[960px]:col-start-3 min-[960px]:justify-self-end min-[960px]:p-2` : "[@media(max-width:900px)]:col-start-2 [@media(max-width:900px)]:row-start-1 min-[1240px]:mt-auto min-[1240px]:pr-3.5"}`}
        role="toolbar"
        aria-label="Trip controls"
      >
        {!online && (
          <span
            className="inline-flex min-h-8 items-center gap-[5px] rounded-pill bg-(--color-sunset-surface) px-2.5 text-[0.75rem] font-semibold text-(--color-sunset-text)"
            role="status"
          >
            <WifiOffIcon size={14} />
            <span className="[@media(max-width:720px)]:hidden [@media(min-width:1240px)_and_(max-width:1499px)]:hidden">
              Offline
            </span>
          </span>
        )}
        {snapshot && (
          <TripMembersPopover
            key={tripId}
            trip={snapshot.trip}
            showAvatars={floatingHeader}
            open={showShare}
            onOpenChange={(nextOpen) => {
              if (nextOpen) setShowTripSettings(false);
              setShowShare(nextOpen);
            }}
            onMembershipChanged={() =>
              void fetchSnapshot({ force: true, silent: true })
            }
            onLeftTrip={() => {
              setShowShare(false);
              onBack();
            }}
          />
        )}
        <button
          type="button"
          className={headerIconClasses(floatingHeader)}
          aria-label="Trip settings"
          title="Trip settings"
          disabled={!snapshot}
          onClick={() => {
            setShowShare(false);
            setShowTripSettings(true);
          }}
        >
          <SettingsIcon size={18} />
        </button>
      </div>
    </>
  );
}
