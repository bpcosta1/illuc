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
  indexBrandClass,
  indexHeaderClass,
  inlineBannerClass,
  mutedCopyClass,
} from "../components/uiClasses";

const tripFilterClass =
  "relative inline-flex min-h-12 items-center gap-2 border-0 bg-transparent p-0 text-[.9375rem] font-semibold text-text-secondary transition-colors hover:text-text-primary aria-pressed:text-text-primary " +
  "after:absolute after:inset-x-0 after:bottom-0 after:h-0.5 after:rounded-pill after:bg-current after:scale-x-0 motion-safe:after:transition-transform motion-safe:after:duration-(--duration-base) aria-pressed:after:scale-x-100";

const tripCardTriggerClass =
  "group grid w-full min-w-0 items-center p-0 text-left text-inherit transition-colors";

const metaChipClass =
  "inline-flex min-w-0 items-center gap-1.5 text-[.8125rem] leading-[1.4] text-text-secondary wrap-anywhere [&>svg]:shrink-0 md:text-sm";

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
    <div className="min-h-dvh flex flex-col">
      <header className={indexHeaderClass}>
        <a
          href="/"
          className={indexBrandClass}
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

      <main id="main-content" className="w-full mx-auto px-[var(--gutter)] trips-home max-w-[calc(1100px_+_2*var(--gutter))] flex flex-col gap-4 pt-5 pb-12 md:gap-5 md:pt-10 md:pb-16">
        {!online && (
          <div className={inlineBannerClass("connection")} role="status">
            <WifiOffIcon size={18} />
            <span>You appear to be offline. Editing requires a connection to your Illuc server.</span>
          </div>
        )}

        {(loading || trips.length > 0 || error) && (
          <div className="flex items-center justify-between gap-4 flex-wrap">
            <h1 className="m-0 text-[clamp(1.75rem,4vw,2.75rem)] tracking-[-.04em] leading-[1.1]">My trips</h1>
            <button type="button" className={btnClass("primary")} onClick={() => setShowNewTrip(true)}>
              <PlusIcon size={18} />
              <span>New trip</span>
            </button>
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
          <div className="flex flex-col gap-5" aria-busy="true" aria-label="Loading trips">
            <div className="my-3 h-6 w-48 rounded-lg bg-surface-subtle" />
            <div className="h-88 rounded-surface bg-surface-subtle motion-safe:animate-pulse" />
            <div className="h-24 rounded-field bg-surface-subtle" />
          </div>
        ) : error && trips.length === 0 ? null : trips.length === 0 ? (
          <section className={emptyJournalCardClass} aria-labelledby="empty-trips-heading">
            <img src={iconUrl} alt="" width={56} height={56} className={emptyJournalIconClass} />
            <h1 id="empty-trips-heading" className={emptyJournalTitleClass}>
              Where to next?
            </h1>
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
            <nav className="mb-5 flex gap-7 border-b [border-bottom-style:solid] border-divider" aria-label="Trip dates">
              {(["upcoming", "past"] as const).map((value) => (
                <button key={value} className={tripFilterClass} type="button" aria-pressed={showPast === (value === "past")} onClick={() => setFilter(value)}>
                  {value === "past" ? "Past" : "Upcoming"}
                  <span className="rounded-pill bg-surface-subtle px-2 py-0.5 text-xs font-medium tabular-nums">
                    {value === "past" ? past.length : upcoming.length}
                  </span>
                </button>
              ))}
            </nav>
            {!visible.length && <p className={mutedCopyClass} role="status">{showPast ? "No past trips." : "No upcoming trips."}</p>}
            {visible.map((trip, index) => {
              const featured = !showPast && index === 0;
              const dayCount = computeTripDayCount(trip.startDate, trip.endDate);
              return (
                <article key={trip.id} className={featured ? "index-trip featured" : "index-trip"}>
                  <button
                    type="button"
                    className={`${tripCardTriggerClass} ${featured
                      ? "mb-3 overflow-hidden rounded-surface border border-solid border-divider bg-surface hover:border-(--color-field-border-hover) md:min-h-88 md:grid-cols-[46%_54%] md:grid-rows-[1fr_auto]"
                      : "grid-cols-[72px_minmax(0,1fr)_auto] gap-3 [border-width:0_0_1px] [border-bottom-style:solid] border-divider bg-transparent py-4 hover:bg-surface-subtle md:grid-cols-[108px_minmax(0,1fr)_auto] md:gap-5 md:px-4 md:py-5"}`}
                    onClick={() => onOpenTrip(trip.id)}
                  >
                    <span className={featured
                      ? "relative h-40 self-stretch overflow-hidden md:[grid-area:1/2/3/3] md:h-auto"
                      : "relative h-16 overflow-hidden rounded-field md:h-20"}>
                      <img alt="" className="absolute inset-0 size-full object-cover motion-safe:transition-transform motion-safe:duration-300 motion-safe:ease-out motion-safe:group-hover:scale-[1.025] motion-safe:group-focus-visible:scale-[1.025]" src={tripPhoto(trip)} loading={featured ? "eager" : "lazy"} />
                    </span>
                    <div className={featured ? "grid min-w-0 gap-3 px-5 pt-5 md:gap-4 md:px-8 md:pt-8" : "grid min-w-0 gap-2"}>
                      {featured && <span className="text-sm font-semibold text-text-secondary">{!trip.startDate ? "Dates to be planned" : trip.startDate > today ? "Next trip" : "In progress"}</span>}
                      <h2 className={`m-0 text-balance wrap-anywhere ${featured
                        ? "text-[clamp(1.75rem,4vw,3.25rem)] leading-[1.08] tracking-[-.04em]"
                        : "text-lg leading-tight tracking-[-.025em] md:text-[1.375rem]"}`}>{trip.title}</h2>
                      <div className="flex flex-wrap gap-x-4 gap-y-2">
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
                    <span className={featured
                      ? "mx-5 my-5 inline-flex min-h-12 items-center gap-3 justify-self-start rounded-pill bg-action px-5 text-sm font-semibold text-on-action transition-colors group-hover:bg-action-hover group-active:bg-action-active md:mx-8 md:mt-6 md:mb-8"
                      : "inline-flex text-text-secondary group-hover:text-text-primary"}>
                      {featured && "Open trip"}
                      <ArrowRightIcon size={18} className="motion-safe:transition-transform motion-safe:group-hover:translate-x-1 motion-safe:group-focus-visible:translate-x-1" />
                    </span>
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
