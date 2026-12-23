import { useCallback, useEffect, useState } from "react";
import coastUrl from "@assets/coast.svg";
import iconUrl from "@assets/icon.svg";
import { isApiError } from "../api/client";
import type { TripSnapshot, TripSummary } from "../api/types";
import { useAuth } from "../lib/auth";
import { computeTripDayCount, formatDateRange } from "../lib/dates";
import { formatTimeZoneFriendly } from "../lib/timezones";
import { isNewStableUpdateAvailable } from "../lib/updates";
import { useOnlineStatus } from "../lib/useOnline";
import { useUpdateStatus } from "../lib/useUpdateStatus";
import {
  AlertIcon,
  ArrowRightIcon,
  CalendarIcon,
  DevicesIcon,
  GlobeIcon,
  LogOutIcon,
  MapPinIcon,
  PlusIcon,
  RefreshIcon,
  WifiOffIcon,
} from "../components/Icons";
import { SessionsDialog } from "../components/SessionsDialog";
import { ThemeButton } from "../components/ThemeButton";
import { TripFormModal } from "../components/TripFormModal";
import { UpdateNoticeCard } from "../components/UpdateNoticeCard";

interface TripsViewProps {
  onOpenTrip: (tripId: string) => void;
}

export function TripsView({ onOpenTrip }: TripsViewProps) {
  const { api, signOut } = useAuth();
  const online = useOnlineStatus();
  const updateStatus = useUpdateStatus({ api, online });

  const [trips, setTrips] = useState<TripSummary[]>([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const [showNewTrip, setShowNewTrip] = useState(false);
  const [showSessions, setShowSessions] = useState(false);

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

  return (
    <div className="page-shell">
      <header className="coastal-hero coastal-hero--trips">
        <img
          src={coastUrl}
          alt="Coastal travel illustration with warm sun, hillside houses, and deep teal sea"
          className="coastal-hero-img"
        />
        <div className="artwork-scrim artwork-scrim--hero" aria-hidden="true" />

        <div className="coastal-hero-bar">
          <div className="glass-control brand-pill">
            <img src={iconUrl} alt="" className="brand-icon" width={28} height={28} />
            <span className="brand-wordmark">Illuc</span>
          </div>

          <div className="hero-actions" role="toolbar" aria-label="Account and appearance">
            <ThemeButton surface="glass" />
            <button
              type="button"
              className="glass-control glass-btn"
              onClick={() => setShowSessions(true)}
              aria-label="Devices and sessions"
            >
              <DevicesIcon size={18} />
              <span className="hide-on-phone">Sessions</span>
            </button>
            <button
              type="button"
              className="glass-control glass-btn"
              onClick={() => void signOut()}
              aria-label="Sign out"
            >
              <LogOutIcon size={18} />
              <span className="hide-on-phone">Sign out</span>
            </button>
          </div>
        </div>

        <div className="coastal-hero-heading">
          <div className="container">
            <h1 className="hero-title">Your travel journal</h1>
            <p className="hero-subtitle">
              Upcoming trips, day-by-day plans, local times, and booking references.
            </p>
          </div>
        </div>
      </header>

      <main id="main-content" className="container page-content">
        {!online && (
          <div className="inline-banner inline-banner--connection" role="status">
            <WifiOffIcon size={18} />
            <span>You appear to be offline. Editing requires a connection to your Illuc server.</span>
          </div>
        )}

        {(loading || trips.length > 0 || error) && (
          <div className="section-bar">
            <div>
              <h2 className="section-title">Trips</h2>
              {!loading && trips.length > 0 && (
                <p className="meta-text tabular">
                  {trips.length} {trips.length === 1 ? "trip" : "trips"}
                </p>
              )}
            </div>
            <div className="section-bar-actions">
              {trips.length > 0 && (
                <button
                  type="button"
                  className="btn btn-secondary"
                  onClick={() => void loadTrips()}
                  disabled={loading}
                  aria-label="Refresh trips"
                >
                  <RefreshIcon size={17} />
                  <span className="hide-on-phone">Refresh</span>
                </button>
              )}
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
          <div className="trip-grid">
            {trips.map((trip) => {
              const dayCount = computeTripDayCount(trip.startDate, trip.endDate);
              return (
                <article key={trip.id} className="trip-card">
                  <button
                    type="button"
                    className="trip-card-trigger"
                    onClick={() => onOpenTrip(trip.id)}
                  >
                    <div className="trip-card-top">
                      <h3 className="trip-card-title">{trip.title}</h3>
                      <span className="trip-card-arrow" aria-hidden="true">
                        <ArrowRightIcon size={18} />
                      </span>
                    </div>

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
                          <span>{formatTimeZoneFriendly(trip.homeTimeZone)}</span>
                        </span>
                      )}
                    </div>

                    {trip.description && (
                      <p className="trip-card-description">{trip.description}</p>
                    )}
                  </button>
                </article>
              );
            })}
          </div>
        )}

        {updateStatus && isNewStableUpdateAvailable(updateStatus) && (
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

      {showSessions && <SessionsDialog onClose={() => setShowSessions(false)} />}
    </div>
  );
}
