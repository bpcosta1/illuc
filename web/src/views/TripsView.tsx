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
    <div className="page-shell">
      <header className="index-header">
        <a
          href="/"
          className="index-brand"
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

      <main id="main-content" className="container page-content trips-home">
        {!online && (
          <div className="inline-banner inline-banner--connection" role="status">
            <WifiOffIcon size={18} />
            <span>You appear to be offline. Editing requires a connection to your Illuc server.</span>
          </div>
        )}

        {(loading || trips.length > 0 || error) && (
          <div className="section-bar">
            <h1 className="index-title">My trips</h1>
            <div className="section-bar-actions">
              <button
                type="button"
                className="btn btn-primary"
                onClick={() => setShowNewTrip(true)}
              >
                <PlusIcon size={18} />
                <span>New trip</span>
              </button>
            </div>
          </div>
        )}

        {error && (
          <div className="inline-banner inline-banner--error" role="alert">
            <AlertIcon size={18} />
            <span className="banner-body">{error}</span>
            <button
              type="button"
              className="btn btn-secondary btn-compact"
              onClick={() => void loadTrips()}
            >
              <RefreshIcon size={15} />
              <span>Retry</span>
            </button>
          </div>
        )}

        {loading ? (
          <div className="trip-grid" aria-busy="true" aria-label="Loading trips">
            {[1, 2, 3].map((idx) => (
              <div key={idx} className="trip-card trip-card--skeleton" aria-hidden="true">
                <div className="skeleton-line skeleton-line--title" />
                <div className="skeleton-line skeleton-line--meta" />
                <div className="skeleton-line skeleton-line--body" />
              </div>
            ))}
          </div>
        ) : trips.length === 0 && !error ? (
          <section className="empty-journal-card" aria-labelledby="empty-trips-heading">
            <img src={iconUrl} alt="" width={56} height={56} className="empty-journal-icon" />
            <h3 id="empty-trips-heading" className="empty-journal-title">
              Where to next?
            </h3>
            <p className="empty-journal-copy">
              Start with a destination. Add stops, flights and bookings as your plans take shape.
            </p>
            <button
              type="button"
              className="btn btn-primary"
              onClick={() => setShowNewTrip(true)}
            >
              <PlusIcon size={18} />
              <span>New trip</span>
            </button>
          </section>
        ) : (
          <section aria-label="My trips">
            <nav className="trip-filter" aria-label="Trip dates">
              <button type="button" aria-pressed={!showPast} onClick={() => setFilter("upcoming")}>Upcoming {upcoming.length}</button>
              <button type="button" aria-pressed={showPast} onClick={() => setFilter("past")}>Past {past.length}</button>
            </nav>
            {!visible.length && <p className="muted-copy">{showPast ? "No past trips." : "No upcoming trips."}</p>}
            {visible.map((trip, index) => {
              const featured = !showPast && index === 0;
              const dayCount = computeTripDayCount(trip.startDate, trip.endDate);
              return (
                <article key={trip.id} className={featured ? "index-trip featured" : "index-trip"}>
                  <button
                    type="button"
                    className="trip-card-trigger"
                    onClick={() => onOpenTrip(trip.id)}
                  >
                    <img alt="" className="trip-photo" src={tripPhoto(trip)} loading={featured ? "eager" : "lazy"} />
                    <div className="trip-copy">
                      {featured && <span className="trip-eyebrow">{!trip.startDate ? "Dates to be planned" : trip.startDate > today ? "Next trip" : "In progress"}</span>}
                      <h3 className="trip-card-title">{trip.title}</h3>
                      <div className="trip-card-meta">
                        <span className="meta-chip tabular">
                          <CalendarIcon size={15} />
                          <span>
                            {formatDateRange(trip.startDate, trip.endDate)}
                            {dayCount ? ` (${dayCount} ${dayCount === 1 ? "day" : "days"})` : ""}
                          </span>
                        </span>

                        <span className="meta-chip tabular">
                          <MapPinIcon size={15} />
                          <span>
                            {trip.stopCount} {trip.stopCount === 1 ? "stop" : "stops"}
                          </span>
                        </span>

                        {trip.homeTimeZone && (
                          <span className="meta-chip" title={trip.homeTimeZone}>
                            <GlobeIcon size={15} />
                            <span>{getTimeZoneEntry(trip.homeTimeZone)?.city ?? trip.homeTimeZone} time</span>
                          </span>
                        )}

                        {(trip.memberCount > 1 || trip.role !== "owner") && (
                          <span className="meta-chip tabular">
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
                        <p className="trip-card-description">{trip.description}</p>
                      )}
                    </div>
                    <span className="open-trip">{featured && "Open trip"}<ArrowRightIcon size={18} /></span>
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
