import { UserMenu } from "../components/UserMenu";
import { useCallback, useEffect, useState } from "react";
import { tripPhoto } from "../lib/photos";
import iconUrl from "@assets/icon.svg";
import { isApiError } from "../api/client";
import type { TripSnapshot, TripSummary } from "../api/types";
import { useAuth } from "../lib/auth";
import { computeTripDayCount, formatDateRange, getTodayIsoDate } from "../lib/dates";
import { getTimeZoneEntry } from "../lib/timezones";
import { isNewStableUpdateAvailable } from "../lib/updates";
import { useOnlineStatus } from "../lib/useOnline";
import { useUpdateStatus } from "../lib/useUpdateStatus";
import {
  AlertIcon,
  ArrowRightIcon,
  CalendarIcon,
  GlobeIcon,
  MapPinIcon,
  PlusIcon,
  RefreshIcon,
  UsersIcon,
  WifiOffIcon,
} from "../components/Icons";
import { TripFormModal } from "../components/TripFormModal";
import { UpdateNoticeCard } from "../components/UpdateNoticeCard";
import {
  bannerBodyClass,
  btnClass,
  emptyJournalCardClass,
  emptyJournalCopyClass,
  emptyJournalIconClass,
  emptyJournalTitleClass,
  inlineBannerClass,
  mutedCopyClass,
} from "../components/uiClasses";

const indexHeaderClass =
  "index-header flex items-center justify-between px-[6%] py-5 border-b [border-bottom-style:solid] border-b-divider " +
  "[&_.btn-secondary]:p-0 [&_.btn-secondary]:w-12 [&_.btn-secondary]:border-0 [@media_(max-width:_700px)]:px-5 " +
  "[@media_(max-width:_700px)]:py-2.5";

const sectionBarActionsClass =
  "flex items-center gap-3 [@media_(max-width:_700px)]:[.trips-home_&_.btn-primary]:fixed " +
  "[@media_(max-width:_700px)]:[.trips-home_&_.btn-primary]:bottom-[calc(16px_+_env(safe-area-inset-bottom))] " +
  "[@media_(max-width:_700px)]:[.trips-home_&_.btn-primary]:[inset-inline:16px] " +
  "[@media_(max-width:_700px)]:[.trips-home_&_.btn-primary]:z-3 " +
  "[@media_(max-width:_700px)]:[.trips-home_&_.btn-primary]:[box-shadow:0_12px_0_16px_var(--color-canvas)]";

const tripCardClass =
  "rounded-surface bg-surface border border-solid border-divider shadow-soft " +
  "[transition:transform_var(--transition-fast),box-shadow_var(--transition-fast),border-color_var(--transition-fast)] overflow-hidden";

const metaChipClass =
  "inline-flex items-center gap-1.5 text-[0.875rem] leading-[1.38] text-text-secondary";

const tripFilterClass =
  "flex items-center gap-8 border-b [border-bottom-style:solid] border-b-divider mb-7 [&_button]:min-h-12 " +
  "[&_button]:border-0 [&_button]:bg-transparent [&_button]:p-0 [&_button]:font-semibold " +
  "[&_button]:text-text-secondary [&_button]:border-b-2 [&_button]:[border-bottom-style:solid] " +
  "[&_button]:border-b-transparent [&_[aria-pressed=true]]:border-current [&_[aria-pressed=true]]:text-text-primary " +
  "[@media_(max-width:_700px)]:mb-4.5";

const tripCardTriggerClass =
  "w-full grid grid-cols-[108px_minmax(0,1fr)_auto] items-center gap-6 [padding:20px_clamp(12px,2vw,24px)] bg-surface " +
  "border-0 border-b [border-bottom-style:solid] border-b-divider text-left text-inherit [&:hover]:bg-surface-subtle " +
  "[.featured_&]:grid-cols-[minmax(0,46fr)_minmax(0,54fr)] [.featured_&]:grid-rows-[1fr_auto] [.featured_&]:min-h-86 " +
  "[.featured_&]:border [.featured_&]:border-solid [.featured_&]:border-divider [.featured_&]:rounded-3xl " +
  "[.featured_&]:overflow-hidden [.featured_&]:p-0 [.featured_&]:gap-[28px_0] [.featured_&]:mb-3 " +
  "[@media_(max-width:_700px)]:grid-cols-[74px_minmax(0,1fr)_auto] [@media_(max-width:_700px)]:gap-3 " +
  "[@media_(max-width:_700px)]:py-4 [@media_(max-width:_700px)]:[.featured_&]:flex " +
  "[@media_(max-width:_700px)]:[.featured_&]:flex-col [@media_(max-width:_700px)]:[.featured_&]:items-stretch " +
  "[@media_(max-width:_700px)]:[.featured_&]:gap-4";

const tripPhotoClass =
  "object-cover rounded-[14px] w-full h-18.5 [.featured_&]:[grid-area:1_/_2_/_3] [.featured_&]:h-full " +
  "[.featured_&]:min-h-full [.featured_&]:max-h-105 [.featured_&]:rounded-none [@media_(max-width:_700px)]:h-15.5 " +
  "[@media_(max-width:_700px)]:[.featured_&]:h-40 [@media_(max-width:_700px)]:[.featured_&]:min-h-0";

const tripCopyClass =
  "grid min-w-0 gap-2 [.featured_&]:px-9 [.featured_&]:pt-9 [.featured_&]:pb-0 [.featured_&]:gap-4 " +
  "[@media_(max-width:_700px)]:[.featured_&]:px-5 [@media_(max-width:_700px)]:[.featured_&]:py-0 " +
  "[@media_(max-width:_700px)]:[.featured_&]:gap-2";

const tripCardTitleClass =
  "m-0 text-[1.375rem] leading-[1.15] tracking-[-.045em] wrap-anywhere " +
  "[.featured_&]:text-[clamp(2.4rem,4.5vw,4.25rem)] [.featured_&]:tracking-[-.065em] [.featured_&]:leading-[1.03] " +
  "[@media_(max-width:_700px)]:text-[1.125rem]";

const openTripClass =
  "flex items-center [.featured_&]:bg-action [.featured_&]:text-on-action [.featured_&]:mx-9 [.featured_&]:mt-0 " +
  "[.featured_&]:mb-9 [.featured_&]:rounded-[50px] [.featured_&]:px-5.5 [.featured_&]:py-3.5 [.featured_&]:gap-3 " +
  "[.featured_&]:justify-self-start [.featured_&]:text-[.9375rem] [.featured_&]:font-semibold " +
  "[@media_(max-width:_700px)]:[.featured_&]:self-end [@media_(max-width:_700px)]:[.featured_&]:bg-transparent " +
  "[@media_(max-width:_700px)]:[.featured_&]:text-inherit [@media_(max-width:_700px)]:[.featured_&]:mx-5 " +
  "[@media_(max-width:_700px)]:[.featured_&]:mt-0 [@media_(max-width:_700px)]:[.featured_&]:mb-4.5 " +
  "[@media_(max-width:_700px)]:[.featured_&]:p-0";

interface TripsViewProps {
  onSettings: () => void;
  onOpenTrip: (tripId: string) => void;
}

export function TripsView({ onSettings, onOpenTrip }: TripsViewProps) {
  const { api, isAdmin } = useAuth();
  const online = useOnlineStatus();
  const updateStatus = useUpdateStatus({ api, online });

  const [trips, setTrips] = useState<TripSummary[]>([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const [showNewTrip, setShowNewTrip] = useState(false);

  const loadTrips = useCallback(async () => {
    setLoading(true);
    setError(null);
    try {
      const response = await api.listTrips();
      setTrips(response.trips);
    } catch (err) {
      setError(
        isApiError(err) ? err.message : "Could not load your trips. Check your connection.",
      );
    } finally {
      setLoading(false);
    }
  }, [api]);

  useEffect(() => {
    let cancelled = false;
    api
      .listTrips()
      .then((response) => {
        if (!cancelled) {
          setTrips(response.trips);
          setError(null);
          setLoading(false);
        }
      })
      .catch((err: unknown) => {
        if (!cancelled) {
          setError(
            isApiError(err) ? err.message : "Could not load your trips. Check your connection.",
          );
          setLoading(false);
        }
      });
    return () => {
      cancelled = true;
    };
  }, [api]);

  const handleCreated = (snapshot: TripSnapshot) => {
    setShowNewTrip(false);
    onOpenTrip(snapshot.trip.id);
  };

  const today = getTodayIsoDate();
  const [filter, setFilter] = useState<"past" | "upcoming">();
  const upcoming = trips.filter((trip) => !trip.endDate || trip.endDate >= today)
    .sort((a, b) => (a.startDate || "9999").localeCompare(b.startDate || "9999"));
  const past = trips.filter((trip) => trip.endDate && trip.endDate < today)
    .sort((a, b) => b.endDate!.localeCompare(a.endDate!));
  const showPast = filter ? filter === "past" : !upcoming.length;
  const visible = showPast ? past : upcoming;

  return (
    <div className="min-h-screen flex flex-col pb-12">
      <header className={indexHeaderClass}>
        <a
          href="/"
          className="flex items-center gap-2.5 text-[1.875rem] font-[750] tracking-[-.045em] no-underline text-inherit"
          aria-label="Illuc home"
          onClick={(event) => {
            if (event.button === 0 && !event.ctrlKey && !event.metaKey && !event.shiftKey && !event.altKey) {
              event.preventDefault();
              window.scrollTo({ top: 0 });
            }
          }}
        >
          <img src={iconUrl} alt="" width={36} height={36} />Illuc
        </a>
        <UserMenu onSettings={onSettings} />
      </header>

      <main id="main-content" className="w-full mx-auto px-[var(--gutter)] trips-home max-w-295 flex flex-col gap-6 [padding-block:48px_80px] [@media_(max-width:_700px)]:[padding-block:26px_104px]">
        {!online && (
          <div className={inlineBannerClass("connection")} role="status">
            <WifiOffIcon size={18} />
            <span>You appear to be offline. Editing requires a connection to your Illuc server.</span>
          </div>
        )}

        {(loading || trips.length > 0 || error) && (
          <div className="flex items-center justify-between gap-4 flex-wrap">
            <h1 className="m-0 text-[clamp(2.25rem,4vw,3.25rem)] tracking-[-.065em] leading-[1.1]">My trips</h1>
            <div className={sectionBarActionsClass}>
              <button
                type="button"
                className={btnClass("primary")}
                onClick={() => setShowNewTrip(true)}
              >
                <PlusIcon size={18} />
                <span>New trip</span>
              </button>
            </div>
          </div>
        )}

        {error && (
          <div className={inlineBannerClass("error")} role="alert">
            <AlertIcon size={18} />
            <span className={bannerBodyClass}>{error}</span>
            <button
              type="button"
              className={btnClass("secondary", { compact: true })}
              onClick={() => void loadTrips()}
            >
              <RefreshIcon size={15} />
              <span>Retry</span>
            </button>
          </div>
        )}

        {loading ? (
          <div className="grid grid-cols-1 gap-5 min-[720px]:grid-cols-2 min-[1080px]:grid-cols-3" aria-busy="true" aria-label="Loading trips">
            {[1, 2, 3].map((idx) => (
              <div key={idx} className={`${tripCardClass} p-6 flex flex-col gap-3`} aria-hidden="true">
                <div className="rounded-lg bg-surface-subtle h-6 w-[68%]" />
                <div className="rounded-lg bg-surface-subtle h-4 w-[52%]" />
                <div className="rounded-lg bg-surface-subtle h-9 w-[92%]" />
              </div>
            ))}
          </div>
        ) : trips.length === 0 && !error ? (
          <section className={emptyJournalCardClass} aria-labelledby="empty-trips-heading">
            <img src={iconUrl} alt="" width={56} height={56} className={emptyJournalIconClass} />
            <h3 id="empty-trips-heading" className={emptyJournalTitleClass}>
              Where to next?
            </h3>
            <p className={emptyJournalCopyClass}>
              Start with a destination. Add stops, flights and bookings as your plans take shape.
            </p>
            <button
              type="button"
              className={btnClass("primary")}
              onClick={() => setShowNewTrip(true)}
            >
              <PlusIcon size={18} />
              <span>New trip</span>
            </button>
          </section>
        ) : (
          <section aria-label="My trips">
            <nav className={tripFilterClass} aria-label="Trip dates">
              <button type="button" aria-pressed={!showPast} onClick={() => setFilter("upcoming")}>Upcoming {upcoming.length}</button>
              <button type="button" aria-pressed={showPast} onClick={() => setFilter("past")}>Past {past.length}</button>
            </nav>
            {!visible.length && <p className={mutedCopyClass}>{showPast ? "No past trips." : "No upcoming trips."}</p>}
            {visible.map((trip, index) => {
              const featured = !showPast && index === 0;
              const dayCount = computeTripDayCount(trip.startDate, trip.endDate);
              return (
                <article key={trip.id} className={featured ? "index-trip featured" : "index-trip"}>
                  <button
                    type="button"
                    className={tripCardTriggerClass}
                    onClick={() => onOpenTrip(trip.id)}
                  >
                    <img alt="" className={tripPhotoClass} src={tripPhoto(trip)} loading={featured ? "eager" : "lazy"} />
                    <div className={tripCopyClass}>
                      {featured && <span className="text-[.75rem] uppercase tracking-[.14em] font-[680]">{!trip.startDate ? "Dates to be planned" : trip.startDate > today ? "Next trip" : "In progress"}</span>}
                      <h3 className={tripCardTitleClass}>{trip.title}</h3>
                      <div className="flex flex-wrap gap-[8px_16px]">
                        <span className={`${metaChipClass} tabular-nums`}>
                          <CalendarIcon size={15} />
                          <span>
                            {formatDateRange(trip.startDate, trip.endDate)}
                            {dayCount ? ` (${dayCount} ${dayCount === 1 ? "day" : "days"})` : ""}
                          </span>
                        </span>

                        <span className={`${metaChipClass} tabular-nums`}>
                          <MapPinIcon size={15} />
                          <span>
                            {trip.stopCount} {trip.stopCount === 1 ? "stop" : "stops"}
                          </span>
                        </span>

                        {trip.homeTimeZone && (
                          <span className={metaChipClass} title={trip.homeTimeZone}>
                            <GlobeIcon size={15} />
                            <span>{getTimeZoneEntry(trip.homeTimeZone)?.city ?? trip.homeTimeZone} time</span>
                          </span>
                        )}

                        {(trip.memberCount > 1 || trip.role !== "owner") && (
                          <span className={`${metaChipClass} tabular-nums`}>
                            <UsersIcon size={15} />
                            <span>
                              {trip.role === "owner"
                                ? `Shared (${trip.memberCount})`
                                : trip.role === "editor"
                                  ? `Editor${trip.owner ? ` · ${trip.owner.displayName}` : ""}`
                                  : `View only${trip.owner ? ` · ${trip.owner.displayName}` : ""}`}
                            </span>
                          </span>
                        )}
                      </div>

                      {trip.description && (
                        <p className="m-0 text-[0.9375rem] leading-[1.5] text-text-secondary line-clamp-2 wrap-anywhere [@media_(max-width:_700px)]:[.index-trip_&]:hidden">
                          {trip.description}
                        </p>
                      )}
                    </div>
                    <span className={openTripClass}>{featured && "Open trip"}<ArrowRightIcon size={18} /></span>
                  </button>
                </article>
              );
            })}
          </section>
        )}

        {isAdmin && updateStatus && isNewStableUpdateAvailable(updateStatus) && (
          <UpdateNoticeCard update={updateStatus} />
        )}
      </main>

      {showNewTrip && (
        <TripFormModal
          mode="create"
          onClose={() => setShowNewTrip(false)}
          onSaved={handleCreated}
        />
      )}

    </div>
  );
}
