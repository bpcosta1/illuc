import { useCallback, useEffect, useMemo, useRef, useState } from "react";
import coastUrl from "@assets/coast.svg";
import iconUrl from "@assets/icon.svg";
import { isApiError, isStaleRevisionError } from "../api/client";
import type { ItineraryStop, PinnedLocation, TripSnapshot } from "../api/types";
import { useAuth } from "../lib/auth";
import {
  buildTripDaySlots,
  computeTripDayCount,
  formatDateRange,
  formatLocalDateLong,
  formatLocalDatePill,
  getTodayIsoDate,
} from "../lib/dates";
import { formatTimeZoneFriendly } from "../lib/timezones";
import { coordinates, dayColors, mapError, useMapsConfig, type Coordinates } from "../lib/maps";
import { TripMap } from "../components/maps/TripMap";
import { useOnlineStatus } from "../lib/useOnline";
import { ConfirmDialog } from "../components/ConfirmDialog";
import {
  AlertIcon,
  ArrowLeftIcon,
  CalendarIcon,
  DevicesIcon,
  EditIcon,
  GlobeIcon,
  LogOutIcon,
  MapPinIcon,
  PlusIcon,
  RefreshIcon,
  TrashIcon,
  WifiOffIcon,
} from "../components/Icons";
import { MoveStopModal } from "../components/MoveStopModal";
import { SessionsDialog } from "../components/SessionsDialog";
import { StopCard } from "../components/StopCard";
import { StopFormModal } from "../components/StopFormModal";
import { ThemeButton } from "../components/ThemeButton";
import { TripFormModal } from "../components/TripFormModal";

interface TripDetailViewProps {
  tripId: string;
  onBack: () => void;
}

type StopEditorState =
  | { mode: "create"; defaultDayDate: string; initialLocation?: PinnedLocation }
  | { mode: "edit"; stop: ItineraryStop; initialLocation?: PinnedLocation; showCoordinates?: boolean };

export function TripDetailView({ tripId, onBack }: TripDetailViewProps) {
  const { api, signOut } = useAuth();
  const online = useOnlineStatus();
  const maps = useMapsConfig(api);
  const [plannerView, setPlannerView] = useState<"itinerary" | "map">("itinerary");
  const [wide, setWide] = useState(() => window.matchMedia("(min-width: 900px)").matches);
  const [selection, setSelection] = useState<{ stopId: string; point: Coordinates }>();
  const [locatingStop, setLocatingStop] = useState<ItineraryStop>();
  const [mapWriteError, setMapWriteError] = useState<string>();
  const [mapConflict, setMapConflict] = useState(false);
  const mapWriteLock = useRef(false);

  useEffect(() => {
    const media = window.matchMedia("(min-width: 900px)");
    const change = () => setWide(media.matches);
    media.addEventListener("change", change);
    return () => media.removeEventListener("change", change);
  }, []);


  const [snapshot, setSnapshot] = useState<TripSnapshot | null>(null);
  const etagRef = useRef<string | null>(null);
  const latestSnapshot = useRef<TripSnapshot | null>(null);

  const [loading, setLoading] = useState(true);
  const [refreshing, setRefreshing] = useState(false);
  const [mutating, setMutating] = useState(false);
  const [loadError, setLoadError] = useState<string | null>(null);
  const [notFound, setNotFound] = useState(false);
  const [actionError, setActionError] = useState<string | null>(null);
  const [conflictNotice, setConflictNotice] = useState<string | null>(null);
  const [statusMessage, setStatusMessage] = useState<string | null>(null);

  // "all" shows every day in order; a YYYY-MM-DD focuses one day.
  const [selectedDay, setSelectedDay] = useState<string>("all");

  const [showEditTrip, setShowEditTrip] = useState(false);
  const [showDeleteTrip, setShowDeleteTrip] = useState(false);
  const [deleteTripError, setDeleteTripError] = useState<string | null>(null);
  const [stopEditor, setStopEditor] = useState<StopEditorState | null>(null);
  const [movingStop, setMovingStop] = useState<ItineraryStop | null>(null);
  const [deletingStop, setDeletingStop] = useState<ItineraryStop | null>(null);
  const [deleteStopError, setDeleteStopError] = useState<string | null>(null);
  const [showSessions, setShowSessions] = useState(false);

  const flashStatus = useCallback((message: string) => {
    setStatusMessage(message);
    window.setTimeout(() => {
      setStatusMessage((prev) => (prev === message ? null : prev));
    }, 3200);
  }, []);

  const acceptSnapshot = useCallback((next: TripSnapshot, etag?: string | null) => {
    if (latestSnapshot.current && latestSnapshot.current.trip.revision > next.trip.revision) {
      return latestSnapshot.current;
    }
    latestSnapshot.current = next;
    setSnapshot(next);
    etagRef.current = etag ?? `"rev-${next.trip.revision}"`;
    setConflictNotice(null);
    return next;
  }, []);

  const fetchSnapshot = useCallback(
    async (options?: { force?: boolean; silent?: boolean }): Promise<TripSnapshot | null> => {
      const force = options?.force ?? false;
      const silent = options?.silent ?? false;

      if (!silent) {
        setRefreshing(true);
      }
      setLoadError(null);
      setNotFound(false);

      try {
        const result = await api.getTripSnapshot(tripId, force ? null : etagRef.current);
        if (result.notModified) return latestSnapshot.current;
        if (result.snapshot) return acceptSnapshot(result.snapshot, result.etag);
        return null;
      } catch (err) {
        if (isApiError(err) && err.kind === "not_found") {
          setNotFound(true);
        } else {
          setLoadError(
            isApiError(err) ? err.message : "Could not load this trip. Check your connection.",
          );
        }
        return null;
      } finally {
        setLoading(false);
        setRefreshing(false);
      }
    },
    [acceptSnapshot, api, tripId],
  );

  useEffect(() => {
    let cancelled = false;
    api
      .getTripSnapshot(tripId)
      .then((result) => {
        if (cancelled) return;
        if (result.snapshot) {
          acceptSnapshot(result.snapshot, result.etag);
          setLoadError(null);
          setNotFound(false);
        }
        setLoading(false);
      })
      .catch((err: unknown) => {
        if (cancelled) return;
        if (isApiError(err) && err.kind === "not_found") {
          setNotFound(true);
        } else {
          setLoadError(
            isApiError(err) ? err.message : "Could not load this trip. Check your connection.",
          );
        }
        setLoading(false);
      });

    return () => {
      cancelled = true;
    };
  }, [acceptSnapshot, api, tripId]);

  const applySnapshot = useCallback((next: TripSnapshot) => {
    acceptSnapshot(next);
    setActionError(null);
  }, [acceptSnapshot]);

  const daySlots = useMemo(() => {
    if (!snapshot) return [];
    return buildTripDaySlots(snapshot.trip, snapshot.days);
  }, [snapshot]);

  const availableDays = useMemo(() => daySlots.map((slot) => slot.date), [daySlots]);

  const activeSelectedDay =
    selectedDay !== "all" && !daySlots.some((slot) => slot.date === selectedDay)
      ? "all"
      : selectedDay;

  const visibleSlots = useMemo(() => {
    if (activeSelectedDay === "all") return daySlots;
    return daySlots.filter((slot) => slot.date === activeSelectedDay);
  }, [daySlots, activeSelectedDay]);

  const totalStops = useMemo(
    () => daySlots.reduce((sum, slot) => sum + slot.stops.length, 0),
    [daySlots],
  );

  const defaultAddDayDate = useMemo(() => {
    if (activeSelectedDay !== "all") return activeSelectedDay;
    if (daySlots[0]) return daySlots[0].date;
    return snapshot?.trip.startDate ?? getTodayIsoDate();
  }, [daySlots, activeSelectedDay, snapshot?.trip.startDate]);

  const handleReorder = async (stop: ItineraryStop, direction: -1 | 1) => {
    if (!snapshot) return;
    const daySlot = daySlots.find((slot) => slot.date === stop.dayDate);
    if (!daySlot) return;

    const currentIndex = daySlot.stops.findIndex((item) => item.id === stop.id);
    const targetIndex = currentIndex + direction;
    if (currentIndex < 0 || targetIndex < 0 || targetIndex >= daySlot.stops.length) return;

    const reordered = [...daySlot.stops];
    const [moved] = reordered.splice(currentIndex, 1);
    if (!moved) return;
    reordered.splice(targetIndex, 0, moved);

    setMutating(true);
    setActionError(null);
    setConflictNotice(null);
    try {
      const updated = await api.reorderDayStops(snapshot.trip.id, {
        expectedRevision: snapshot.trip.revision,
        dayDate: stop.dayDate,
        stopIds: reordered.map((item) => item.id),
      });
      applySnapshot(updated);
      flashStatus(`Reordered "${stop.title}".`);
    } catch (err) {
      if (isStaleRevisionError(err)) {
        setConflictNotice(
          `This itinerary changed elsewhere (rev ${err.currentRevision ?? "newer"}). Reload the latest version before reordering.`,
        );
      } else {
        setActionError(isApiError(err) ? err.message : "Could not reorder stops.");
      }
    } finally {
      setMutating(false);
    }
  };

  const handleDeleteStopConfirm = async () => {
    if (!snapshot || !deletingStop) return;
    setMutating(true);
    setDeleteStopError(null);
    try {
      const updated = await api.deleteStop(
        snapshot.trip.id,
        deletingStop.id,
        snapshot.trip.revision,
      );
      const removedTitle = deletingStop.title;
      setDeletingStop(null);
      applySnapshot(updated);
      flashStatus(`Removed "${removedTitle}".`);
    } catch (err) {
      if (isStaleRevisionError(err)) {
        setDeleteStopError(
          "This trip was updated on another device. Reload the latest itinerary before deleting.",
        );
        setConflictNotice(
          `Itinerary changed elsewhere (rev ${err.currentRevision ?? "newer"}). Reload to see the latest stops.`,
        );
      } else {
        setDeleteStopError(isApiError(err) ? err.message : "Could not delete this stop.");
      }
    } finally {
      setMutating(false);
    }
  };

  const handleDeleteTripConfirm = async () => {
    if (!snapshot) return;
    setMutating(true);
    setDeleteTripError(null);
    try {
      await api.deleteTrip(snapshot.trip.id, snapshot.trip.revision);
      setShowDeleteTrip(false);
      onBack();
    } catch (err) {
      if (isStaleRevisionError(err)) {
        setDeleteTripError(
          "This trip was edited on another device. Close this dialog and reload the latest version before deleting.",
        );
      } else {
        setDeleteTripError(isApiError(err) ? err.message : "Could not delete this trip.");
      }
    } finally {
      setMutating(false);
    }
  };

  function selectDay(day: string) {
    setSelectedDay(day);
    setSelection(undefined);
    setLocatingStop(undefined);
  }

  function focusStop(stop: ItineraryStop, switchPane: boolean) {
    if (switchPane) setPlannerView("itinerary");
    requestAnimationFrame(() => {
      const row = document.getElementById(`itinerary-stop-${stop.id}`);
      row?.focus({ preventScroll: true });
      row?.scrollIntoView?.({ block: "nearest" });
    });
  }

  function showOnMap(stop: ItineraryStop) {
    const point = coordinates(stop.location) ?? coordinates(stop.arrivalLocation);
    if (!point) return;
    setSelection({ stopId: stop.id, point });
    setPlannerView("map");
    if (!wide) requestAnimationFrame(() => {
      document.querySelector<HTMLElement>(".trip-map-title h2")?.focus({ preventScroll: true });
      document.querySelector(".trip-map")?.scrollIntoView({ block: "nearest" });
    });
  }

  function locateStop(stop?: ItineraryStop) {
    setLocatingStop(stop);
    if (!stop) return;
    setPlannerView("map");
    showOnMap(stop);
  }

  function reportMapConflict() {
    setMapConflict(true);
    setMapWriteError("The trip changed elsewhere. Reload the latest itinerary and review your changes.");
  }

  async function writeMapChange(write: () => Promise<TripSnapshot>, message: string) {
    if (mutating || mapWriteLock.current) return false;
    mapWriteLock.current = true;
    setMutating(true);
    setMapWriteError(undefined);
    setMapConflict(false);
    try {
      applySnapshot(await write());
      flashStatus(message);
      return true;
    } catch (error) {
      if (isStaleRevisionError(error)) reportMapConflict();
      else setMapWriteError(mapError(error));
      return false;
    } finally {
      mapWriteLock.current = false;
      setMutating(false);
    }
  }

  async function reloadMapChanges() {
    const latest = await fetchSnapshot({ force: true });
    if (latest) {
      setMapWriteError(undefined);
      setMapConflict(false);
    }
    return latest;
  }

  const mapFeedback = mapWriteError && (
    <div className="inline-banner inline-banner--error" role="alert">
      <span>{mapWriteError}</span>
      {mapConflict && <button className="btn-link" type="button" disabled={refreshing} onClick={() => void reloadMapChanges()}>Reload trip</button>}
    </div>
  );

  const dayCount = computeTripDayCount(snapshot?.trip.startDate, snapshot?.trip.endDate);

  return (
    <div className="page-shell">
      <header className="coastal-hero coastal-hero--detail planner-hero">
        <img
          src={coastUrl}
          alt="Coastal travel illustration"
          className="coastal-hero-img"
        />
        <div className="artwork-scrim artwork-scrim--detail" aria-hidden="true" />

        <div className="coastal-hero-bar">
          <div className="hero-nav-left">
            <button
              type="button"
              className="glass-control glass-btn"
              onClick={onBack}
              aria-label="Back to trips"
            >
              <ArrowLeftIcon size={18} />
              <span>Trips</span>
            </button>
            <div className="glass-control brand-pill hide-on-phone">
              <img src={iconUrl} alt="" className="brand-icon" width={24} height={24} />
              <span className="brand-wordmark">Illuc</span>
            </div>
          </div>

          <div className="hero-actions" role="toolbar" aria-label="Trip controls">
            <button
              type="button"
              className="glass-control glass-btn"
              onClick={() => void fetchSnapshot({ force: false })}
              disabled={refreshing}
              aria-label="Refresh itinerary"
              title="Refresh itinerary"
            >
              <RefreshIcon size={18} className={refreshing ? "spin" : undefined} />
              <span className="hide-on-phone">{refreshing ? "Syncing..." : "Refresh"}</span>
            </button>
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
      </header>

      <main id="main-content" className="container detail-main planner-main">
        {loading ? (
          <section className="trip-overview-card" aria-busy="true" aria-label="Loading trip">
            <div className="skeleton-line skeleton-line--title" />
            <div className="skeleton-line skeleton-line--meta" />
            <div className="skeleton-line skeleton-line--body" />
          </section>
        ) : notFound ? (
          <section className="empty-journal-card">
            <h1 className="empty-journal-title">Trip not found</h1>
            <p className="empty-journal-copy">
              This trip may have been deleted on another device, or the link is no longer valid.
            </p>
            <button type="button" className="btn btn-primary" onClick={onBack}>
              <ArrowLeftIcon size={18} />
              <span>Back to trips</span>
            </button>
          </section>
        ) : loadError && !snapshot ? (
          <section className="empty-journal-card">
            <AlertIcon size={36} />
            <h1 className="empty-journal-title">Could not load trip</h1>
            <p className="empty-journal-copy">{loadError}</p>
            <div className="dialog-actions">
              <button type="button" className="btn btn-secondary" onClick={onBack}>
                Back to trips
              </button>
              <button
                type="button"
                className="btn btn-primary"
                onClick={() => void fetchSnapshot({ force: true })}
              >
                <RefreshIcon size={16} />
                <span>Try again</span>
              </button>
            </div>
          </section>
        ) : snapshot ? (
          <>
            {/* Solid opaque trip header card */}
            <section
              className="trip-overview-card"
              aria-labelledby="trip-heading"
              data-revision={snapshot.trip.revision}
            >
              <div className="trip-overview-top">
                <div className="trip-overview-copy">
                  <h1 id="trip-heading" className="page-title trip-detail-title">
                    {snapshot.trip.title}
                  </h1>

                  <div className="trip-card-meta">
                    <span className="meta-chip tabular">
                      <CalendarIcon size={15} />
                      <span>
                        {formatDateRange(snapshot.trip.startDate, snapshot.trip.endDate)}
                        {dayCount ? ` (${dayCount} ${dayCount === 1 ? "day" : "days"})` : ""}
                      </span>
                    </span>

                    <span className="meta-chip tabular">
                      <MapPinIcon size={15} />
                      <span>
                        {totalStops} {totalStops === 1 ? "stop" : "stops"}
                      </span>
                    </span>

                    {snapshot.trip.homeTimeZone && (
                      <span className="meta-chip" title={snapshot.trip.homeTimeZone}>
                        <GlobeIcon size={15} />
                        <span>{formatTimeZoneFriendly(snapshot.trip.homeTimeZone)}</span>
                      </span>
                    )}
                  </div>

                  {snapshot.trip.description && (
                    <p className="trip-overview-description">{snapshot.trip.description}</p>
                  )}
                </div>

                <div className="trip-overview-actions">
                  <button
                    type="button"
                    className="btn btn-primary"
                    onClick={() =>
                      setStopEditor({ mode: "create", defaultDayDate: defaultAddDayDate })
                    }
                  >
                    <PlusIcon size={18} />
                    <span>Add stop</span>
                  </button>
                  <button
                    type="button"
                    className="btn btn-secondary"
                    onClick={() => setShowEditTrip(true)}
                  >
                    <EditIcon size={17} />
                    <span>Edit trip</span>
                  </button>
                  <button
                    type="button"
                    className="btn btn-ghost-danger"
                    aria-label="Delete"
                    onClick={() => {
                      setDeleteTripError(null);
                      setShowDeleteTrip(true);
                    }}
                  >
                    <TrashIcon size={17} />
                    <span>Delete</span>
                  </button>
                </div>
              </div>
            </section>

            {/* Inline feedback banners */}
            <div className="feedback-stack" aria-live="polite">
              {!online && (
                <div className="inline-banner inline-banner--connection" role="status">
                  <WifiOffIcon size={18} />
                  <span>You are offline. Changes cannot be saved until you reconnect.</span>
                </div>
              )}

              {conflictNotice && (
                <div className="conflict-card" role="alert">
                  <div className="conflict-card-header">
                    <AlertIcon size={20} />
                    <div>
                      <h2 className="conflict-card-title">Itinerary updated on another device</h2>
                      <p className="conflict-card-copy">{conflictNotice}</p>
                    </div>
                  </div>
                  <div className="conflict-card-actions">
                    <button
                      type="button"
                      className="btn btn-primary"
                      onClick={() => void fetchSnapshot({ force: true })}
                      disabled={refreshing}
                    >
                      <RefreshIcon size={16} />
                      <span>{refreshing ? "Reloading..." : "Reload latest itinerary"}</span>
                    </button>
                  </div>
                </div>
              )}

              {actionError && (
                <div className="inline-banner inline-banner--error" role="alert">
                  <AlertIcon size={18} />
                  <span>{actionError}</span>
                </div>
              )}

              {statusMessage && (
                <div className="inline-banner inline-banner--info" role="status">
                  <span>{statusMessage}</span>
                </div>
              )}
            </div>

            <div className="itinerary-workspace planner-workspace">
              {daySlots.length > 0 && (
                <aside className="day-nav-rail" aria-label="Trip days">
                  <div className="day-nav-card">
                    <div className="day-nav-header">
                      <h2 className="day-nav-title">Days</h2>
                      <span className="meta-text tabular">
                        {daySlots.length} {daySlots.length === 1 ? "day" : "days"}
                      </span>
                    </div>

                    <nav className="day-pill-list" aria-label="Filter itinerary by day">
                      <button
                        type="button"
                        className={`day-nav-item ${activeSelectedDay === "all" ? "day-nav-item--selected" : ""}`}
                        aria-current={activeSelectedDay === "all" ? "page" : undefined}
                        onClick={() => selectDay("all")}
                      >
                        <span className="day-nav-item-label">All days</span>
                        <span className="day-nav-count tabular">{totalStops}</span>
                      </button>

                      {daySlots.map((slot) => {
                        const pill = formatLocalDatePill(slot.date);
                        const active = activeSelectedDay === slot.date;
                        return (
                          <button
                            key={slot.date}
                            type="button"
                            className={`day-nav-item ${active ? "day-nav-item--selected" : ""}`}
                            aria-current={active ? "page" : undefined}
                            onClick={() => selectDay(slot.date)}
                          >
                            <span className="day-nav-item-text">
                              <strong className="day-nav-item-label tabular">
                                <i className="day-color-dot" aria-hidden="true" style={{ backgroundColor: dayColors[daySlots.indexOf(slot) % dayColors.length] }} />
                                {slot.dayNumber ? `Day ${slot.dayNumber}` : pill.weekday}
                              </strong>
                              <span className="day-nav-item-sub tabular">
                                {pill.weekday}, {pill.monthDay}
                              </span>
                            </span>
                            <span
                              className={`day-nav-count tabular ${slot.stops.length === 0 ? "day-nav-count--empty" : ""}`}
                            >
                              {slot.stops.length}
                            </span>
                          </button>
                        );
                      })}
                    </nav>
                  </div>
                </aside>
              )}

              {!wide && (
                <div className="map-segments planner-view-toggle" role="group" aria-label="Planner view">
                  <button type="button" aria-pressed={plannerView === "itinerary"} onClick={() => setPlannerView("itinerary")}>Itinerary</button>
                  <button type="button" aria-pressed={plannerView === "map"} onClick={() => setPlannerView("map")}>Map</button>
                </div>
              )}
              <section className="itinerary-stream" aria-label="Day-by-day itinerary" hidden={!wide && plannerView !== "itinerary"}>
                {daySlots.length === 0 ? (
                  <div className="empty-journal-card">
                    <img src={iconUrl} alt="" width={48} height={48} className="empty-journal-icon" />
                    <h2 className="empty-journal-title">No stops yet</h2>
                    <p className="empty-journal-copy">
                      Add your first flight, hotel check-in, meal, or activity. You can also set
                      trip dates in Edit trip to outline every day ahead of time.
                    </p>
                    <button
                      type="button"
                      className="btn btn-primary"
                      onClick={() =>
                        setStopEditor({ mode: "create", defaultDayDate: defaultAddDayDate })
                      }
                    >
                      <PlusIcon size={18} />
                      <span>Add stop</span>
                    </button>
                  </div>
                ) : (
                  <div className="day-sections">
                    {visibleSlots.map((slot) => (
                      <section
                        key={slot.date}
                        className="day-section"
                        aria-labelledby={`day-heading-${slot.date}`}
                      >
                        <div className="day-section-header">
                          <div className="day-section-title-wrap">
                            <div className="day-section-badges">
                              {slot.dayNumber && (
                                <span className="pill pill--selected tabular">
                                  Day {slot.dayNumber}
                                </span>
                              )}
                              {slot.isOutsideTripRange && (
                                <span className="pill pill--sunset">Outside trip dates</span>
                              )}
                            </div>
                            <h3 id={`day-heading-${slot.date}`} className="day-section-title tabular">
                              {formatLocalDateLong(slot.date)}
                            </h3>
                          </div>

                          <button
                            type="button"
                            className="btn btn-secondary btn-compact"
                            onClick={() =>
                              setStopEditor({ mode: "create", defaultDayDate: slot.date })
                            }
                            aria-label={`Add stop on ${formatLocalDateLong(slot.date)}`}
                          >
                            <PlusIcon size={16} />
                            <span>Add stop</span>
                          </button>
                        </div>

                        {slot.stops.length === 0 ? (
                          <div className="empty-day-card">
                            <p className="muted-copy">No stops planned for this day yet.</p>
                            <button
                              type="button"
                              className="btn btn-secondary btn-compact"
                              onClick={() =>
                                setStopEditor({ mode: "create", defaultDayDate: slot.date })
                              }
                            >
                              <PlusIcon size={16} />
                              <span>Add stop</span>
                            </button>
                          </div>
                        ) : (
                          <ol className="timeline-list">
                            {slot.stops.map((stop, idx) => (
                              <StopCard
                                key={stop.id}
                                stop={stop}
                                index={idx}
                                totalOnDay={slot.stops.length}
                                busy={mutating}
                                mapSelected={selection?.stopId === stop.id}
                                mapColor={dayColors[daySlots.indexOf(slot) % dayColors.length]}
                                onShowOnMap={maps.config?.style.url && (coordinates(stop.location) || coordinates(stop.arrivalLocation)) ? showOnMap : undefined}
                                onLocate={(maps.config?.capabilities.manualPins || maps.config?.capabilities.geocoding) ? locateStop : undefined}
                                onEdit={(item) => setStopEditor({ mode: "edit", stop: item })}
                                onMoveUp={(item) => void handleReorder(item, -1)}
                                onMoveDown={(item) => void handleReorder(item, 1)}
                                onMoveDay={(item) => setMovingStop(item)}
                                onDelete={(item) => {
                                  setDeleteStopError(null);
                                  setDeletingStop(item);
                                }}
                              />
                            ))}
                          </ol>
                        )}
                      </section>
                    ))}
                  </div>
                )}
              </section>
              <div className="planner-map-pane" hidden={!wide && plannerView !== "map"}>
                {mapFeedback}
                <TripMap api={api} config={maps.config} configError={maps.error} retryConfig={maps.retry}
                  snapshot={snapshot} days={daySlots} selectedDay={activeSelectedDay} defaultDay={defaultAddDayDate}
                  selection={selection} locatingStop={locatingStop} online={online} busy={mutating}
                  feedback={mapWriteError} reload={mapConflict ? reloadMapChanges : undefined}
                  write={writeMapChange} onConflict={reportMapConflict}
                  onMapSelect={(stop, point) => {
                    setSelection({ stopId: stop.id, point });
                    if (wide) focusStop(stop, false);
                  }}
                  onViewStop={(stop) => focusStop(stop, true)}
                  onLocate={locateStop}
                  onEditLocation={(stop, initialLocation) => {
                    setLocatingStop(undefined);
                    setStopEditor({ mode: "edit", stop, initialLocation, showCoordinates: true });
                  }}
                  onAddLocation={(initialLocation, defaultDayDate) => setStopEditor({ mode: "create", initialLocation, defaultDayDate })}
                  onAddedSavedPlace={selectDay}
                  visible={wide || plannerView === "map"} />
              </div>
            </div>
          </>
        ) : null}
      </main>

      {showEditTrip && snapshot && (
        <TripFormModal
          mode="edit"
          initialTrip={snapshot.trip}
          mapsConfig={maps.config}
          searchBias={daySlots.flatMap((day) => day.stops).map((stop) => coordinates(stop.location)).find(Boolean)}
          onClose={() => setShowEditTrip(false)}
          onSaved={(updated) => {
            setShowEditTrip(false);
            applySnapshot(updated);
            flashStatus("Trip details saved.");
          }}
          onReloadLatest={() => fetchSnapshot({ force: true })}
        />
      )}

      {stopEditor && snapshot && (
        <StopFormModal
          mode={stopEditor.mode}
          trip={snapshot.trip}
          availableDays={availableDays}
          defaultDayDate={
            stopEditor.mode === "create" ? stopEditor.defaultDayDate : stopEditor.stop.dayDate
          }
          initialStop={stopEditor.mode === "edit" ? stopEditor.stop : undefined}
          initialLocation={stopEditor.initialLocation}
          revealCoordinates={stopEditor.mode === "edit" && stopEditor.showCoordinates}
          mapsConfig={maps.config}
          searchBias={visibleSlots.flatMap((day) => day.stops).map((stop) => coordinates(stop.location)).find(Boolean)
            ?? coordinates(snapshot.trip.destination)}
          onClose={() => setStopEditor(null)}
          onSaved={(updated, savedStop) => {
            setStopEditor(null);
            applySnapshot(updated);
            if (stopEditor.initialLocation || selection?.stopId === savedStop.id) {
              const point = coordinates(savedStop.location) ?? coordinates(savedStop.arrivalLocation);
              setSelection(point ? { stopId: savedStop.id, point } : undefined);
            }
            if (selectedDay !== "all" && selectedDay !== savedStop.dayDate) {
              setSelectedDay(savedStop.dayDate);
            }
            flashStatus(
              stopEditor.mode === "create"
                ? `Added "${savedStop.title}".`
                : `Saved "${savedStop.title}".`,
            );
          }}
          onReloadLatest={() => fetchSnapshot({ force: true })}
        />
      )}

      {movingStop && snapshot && (
        <MoveStopModal
          snapshot={snapshot}
          daySlots={daySlots}
          stop={movingStop}
          onClose={() => setMovingStop(null)}
          onMoved={(updated, targetDayDate) => {
            const movedTitle = movingStop.title;
            setMovingStop(null);
            applySnapshot(updated);
            if (selectedDay !== "all") {
              setSelectedDay(targetDayDate);
            }
            flashStatus(`Moved "${movedTitle}" to ${formatLocalDateLong(targetDayDate)}.`);
          }}
          onReloadLatest={() => fetchSnapshot({ force: true })}
        />
      )}

      {deletingStop && (
        <ConfirmDialog
          title="Delete stop?"
          message={`Remove "${deletingStop.title}" and its booking references from this itinerary? This cannot be undone.`}
          confirmLabel="Delete stop"
          destructive
          busy={mutating}
          error={deleteStopError}
          onConfirm={() => void handleDeleteStopConfirm()}
          onCancel={() => setDeletingStop(null)}
        />
      )}

      {showDeleteTrip && snapshot && (
        <ConfirmDialog
          title="Delete trip?"
          message={`Delete "${snapshot.trip.title}" along with all ${totalStops} ${
            totalStops === 1 ? "stop" : "stops"
          } and booking references? This cannot be undone.`}
          confirmLabel="Delete trip"
          destructive
          busy={mutating}
          error={deleteTripError}
          onConfirm={() => void handleDeleteTripConfirm()}
          onCancel={() => setShowDeleteTrip(false)}
        />
      )}

      {showSessions && <SessionsDialog onClose={() => setShowSessions(false)} />}
    </div>
  );
}
