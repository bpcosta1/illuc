import { useCallback, useEffect, useMemo, useRef, useState } from "react";
import iconUrl from "@assets/icon.svg";
import { isApiError, isStaleRevisionError } from "../api/client";
import type {
  ItineraryStop,
  PinnedLocation,
  StopCategory,
  TripSnapshot,
} from "../api/types";
import { useAuth } from "../lib/auth";
import {
  buildTripDaySlots,
  computeTripDayCount,
  formatDateRange,
  formatLocalDateLong,
  getTodayIsoDate,
} from "../lib/dates";
import { coordinates, mapError, useMapsConfig, type Coordinates } from "../lib/maps";
import { formatTimeZoneFriendly } from "../lib/timezones";
import { useOnlineStatus } from "../lib/useOnline";
import { ConfirmDialog } from "../components/ConfirmDialog";
import {
  AlertIcon,
  ArrowLeftIcon,
  CalendarIcon,
  DevicesIcon,
  EditIcon,
  GlobeIcon,
  InfoIcon,
  ListIcon,
  LogOutIcon,
  MapIcon,
  MapPinIcon,
  PlaneIcon,
  RefreshIcon,
  TicketIcon,
  WifiOffIcon,
} from "../components/Icons";
import { MoveStopModal } from "../components/MoveStopModal";
import { SessionsDialog } from "../components/SessionsDialog";
import { StopFormModal } from "../components/StopFormModal";
import { ThemeButton } from "../components/ThemeButton";
import { TripFormModal } from "../components/TripFormModal";
import { TripBookingsTab } from "../components/trip/TripBookingsTab";
import { TripDetailsTab } from "../components/trip/TripDetailsTab";
import { TripItineraryTab } from "../components/trip/TripItineraryTab";
import { TripPlanWorkspace } from "../components/trip/TripPlanWorkspace";
import { TripTransportsTab } from "../components/trip/TripTransportsTab";

interface TripDetailViewProps {
  tripId: string;
  onBack: () => void;
}

type WorkspaceTab = "plan" | "itinerary" | "transports" | "bookings" | "details";

type StopEditorState =
  | {
      mode: "create";
      defaultDayDate: string;
      defaultCategory?: StopCategory;
      initialLocation?: PinnedLocation;
    }
  | {
      mode: "edit";
      stop: ItineraryStop;
      initialLocation?: PinnedLocation;
      showCoordinates?: boolean;
    };

export function TripDetailView({ tripId, onBack }: TripDetailViewProps) {
  const { api, signOut } = useAuth();
  const online = useOnlineStatus();
  const maps = useMapsConfig(api);

  const [workspaceTab, setWorkspaceTab] = useState<WorkspaceTab>("plan");
  const [wide, setWide] = useState(() => window.matchMedia("(min-width: 960px)").matches);
  const [basemap, setBasemap] = useState(() => {
    try {
      return localStorage.getItem("illuc.basemap") !== "hidden";
    } catch {
      return true;
    }
  });

  const [selection, setSelection] = useState<{ stopId: string; point: Coordinates }>();
  const [locatingStop, setLocatingStop] = useState<ItineraryStop>();
  const [mapWriteError, setMapWriteError] = useState<string>();
  const [mapConflict, setMapConflict] = useState(false);
  const mapWriteLock = useRef(false);

  useEffect(() => {
    const media = window.matchMedia("(min-width: 960px)");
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

  const applySnapshot = useCallback(
    (next: TripSnapshot) => {
      acceptSnapshot(next);
      setActionError(null);
    },
    [acceptSnapshot],
  );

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

  const transportCount = useMemo(
    () =>
      daySlots.reduce(
        (sum, slot) =>
          sum +
          slot.stops.filter((stop) => stop.category === "flight" || stop.category === "transit")
            .length,
        0,
      ),
    [daySlots],
  );

  const bookingCount = useMemo(
    () =>
      daySlots.reduce(
        (sum, slot) => sum + slot.stops.reduce((acc, stop) => acc + stop.bookings.length, 0),
        0,
      ),
    [daySlots],
  );

  const defaultAddDayDate = useMemo(() => {
    if (activeSelectedDay !== "all") return activeSelectedDay;
    if (daySlots[0]) return daySlots[0].date;
    return snapshot?.trip.startDate ?? getTodayIsoDate();
  }, [daySlots, activeSelectedDay, snapshot?.trip.startDate]);

  const handleToggleBasemap = () => {
    setBasemap((prev) => {
      const next = !prev;
      try {
        localStorage.setItem("illuc.basemap", next ? "shown" : "hidden");
      } catch {
        // Storage may be disabled.
      }
      return next;
    });
  };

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
      if (selection?.stopId === deletingStop.id) {
        setSelection(undefined);
      }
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

  function focusStopInDom(stop: ItineraryStop, switchToItinerary: boolean) {
    if (switchToItinerary) setWorkspaceTab("itinerary");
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
    setWorkspaceTab("plan");
  }

  function locateStop(stop?: ItineraryStop) {
    setLocatingStop(stop);
    if (!stop) return;
    setWorkspaceTab("plan");
    const point = coordinates(stop.location) ?? coordinates(stop.arrivalLocation);
    if (point) setSelection({ stopId: stop.id, point });
  }

  function reportMapConflict() {
    setMapConflict(true);
    setMapWriteError(
      "The trip changed elsewhere. Reload the latest itinerary and review your changes.",
    );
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

  const dayCount = computeTripDayCount(snapshot?.trip.startDate, snapshot?.trip.endDate);
  const homeTzLabel = snapshot?.trip.homeTimeZone
    ? formatTimeZoneFriendly(snapshot.trip.homeTimeZone)
    : null;
  const destinationLabel = snapshot?.trip.destination?.name?.trim() || null;
  const showDestinationChip = Boolean(
    destinationLabel && destinationLabel.toLowerCase() !== homeTzLabel?.toLowerCase(),
  );
  const isPlanMode = Boolean(snapshot && workspaceTab === "plan");

  const hasFeedback = Boolean(!online || conflictNotice || actionError || mapWriteError || statusMessage);

  return (
    <div
      className={`trip-workspace-shell ${isPlanMode ? "trip-workspace-shell--plan" : ""}`}
      data-revision={snapshot?.trip.revision}
    >
      {/* Compact Two-Tier Trip Workspace Header */}
      <header className="trip-header">
        <div className="trip-header-top">
          <div className="trip-header-left">
            <img src={iconUrl} alt="" className="trip-header-brand-icon" width={28} height={28} />
            <button
              type="button"
              className="trip-header-btn"
              onClick={onBack}
              aria-label="Back to trips"
            >
              <ArrowLeftIcon size={17} />
              <span className="hide-on-phone">Trips</span>
            </button>

            {snapshot && (
              <div className="trip-header-identity">
                <h1 id="trip-heading" className="trip-header-title">
                  {snapshot.trip.title}
                </h1>
                <div className="trip-header-meta">
                  <span className="trip-meta-chip tabular">
                    <CalendarIcon size={13} />
                    <span>
                      {formatDateRange(snapshot.trip.startDate, snapshot.trip.endDate)}
                      {dayCount ? ` (${dayCount}d)` : ""}
                    </span>
                  </span>
                  {showDestinationChip && destinationLabel && (
                    <span className="trip-meta-chip trip-meta-chip--secondary">
                      <MapPinIcon size={13} />
                      <span>{destinationLabel}</span>
                    </span>
                  )}
                  {snapshot.trip.homeTimeZone && homeTzLabel && (
                    <span
                      className="trip-meta-chip trip-meta-chip--secondary"
                      title={snapshot.trip.homeTimeZone}
                    >
                      <GlobeIcon size={13} />
                      <span>{homeTzLabel}</span>
                    </span>
                  )}
                </div>
              </div>
            )}

            {snapshot && (
              <button
                type="button"
                className="trip-header-btn trip-header-btn--subtle"
                onClick={() => setShowEditTrip(true)}
                aria-label="Edit trip"
                title="Edit trip"
              >
                <EditIcon size={16} />
                <span className="hide-on-phone">Edit trip</span>
              </button>
            )}
          </div>

          <div className="trip-header-right" role="toolbar" aria-label="Trip controls">
            {!online && (
              <span className="trip-offline-badge" role="status">
                <WifiOffIcon size={14} />
                <span className="hide-on-phone">Offline</span>
              </span>
            )}
            <button
              type="button"
              className="trip-header-btn"
              onClick={() => void fetchSnapshot({ force: false })}
              disabled={refreshing}
              aria-label="Refresh itinerary"
              title="Refresh itinerary"
            >
              <RefreshIcon size={17} className={refreshing ? "spin" : undefined} />
              <span className="hide-on-phone">{refreshing ? "Syncing..." : "Refresh"}</span>
            </button>
            <ThemeButton surface="solid" />
            <button
              type="button"
              className="trip-header-btn"
              onClick={() => setShowSessions(true)}
              aria-label="Devices and sessions"
              title="Sessions"
            >
              <DevicesIcon size={17} />
              <span className="hide-on-phone">Sessions</span>
            </button>
            <button
              type="button"
              className="trip-header-btn"
              onClick={() => void signOut()}
              aria-label="Sign out"
              title="Sign out"
            >
              <LogOutIcon size={17} />
              <span className="hide-on-phone">Sign out</span>
            </button>
          </div>
        </div>

        {snapshot && (
          <div className="trip-header-tabs-bar">
            <div className="trip-workspace-tabs" role="tablist" aria-label="Trip workspace">
              <button
                type="button"
                role="tab"
                aria-selected={workspaceTab === "plan"}
                className={`trip-tab-btn ${workspaceTab === "plan" ? "trip-tab-btn--active" : ""}`}
                onClick={() => setWorkspaceTab("plan")}
              >
                <MapIcon size={15} />
                <span>Plan</span>
              </button>
              <button
                type="button"
                role="tab"
                aria-selected={workspaceTab === "itinerary"}
                className={`trip-tab-btn ${workspaceTab === "itinerary" ? "trip-tab-btn--active" : ""}`}
                onClick={() => setWorkspaceTab("itinerary")}
              >
                <ListIcon size={15} />
                <span>Itinerary</span>
              </button>
              <button
                type="button"
                role="tab"
                aria-selected={workspaceTab === "transports"}
                className={`trip-tab-btn ${workspaceTab === "transports" ? "trip-tab-btn--active" : ""}`}
                onClick={() => setWorkspaceTab("transports")}
              >
                <PlaneIcon size={15} />
                <span>Transports</span>
                {transportCount > 0 && <span className="trip-tab-count tabular">{transportCount}</span>}
              </button>
              <button
                type="button"
                role="tab"
                aria-selected={workspaceTab === "bookings"}
                className={`trip-tab-btn ${workspaceTab === "bookings" ? "trip-tab-btn--active" : ""}`}
                onClick={() => setWorkspaceTab("bookings")}
              >
                <TicketIcon size={15} />
                <span>Bookings</span>
                {bookingCount > 0 && <span className="trip-tab-count tabular">{bookingCount}</span>}
              </button>
              <button
                type="button"
                role="tab"
                aria-selected={workspaceTab === "details"}
                className={`trip-tab-btn ${workspaceTab === "details" ? "trip-tab-btn--active" : ""}`}
                onClick={() => setWorkspaceTab("details")}
              >
                <InfoIcon size={15} />
                <span>Details</span>
              </button>
            </div>
          </div>
        )}
      </header>

      <main
        id="main-content"
        className={isPlanMode ? "trip-workspace-main trip-workspace-main--plan" : "trip-workspace-main"}
      >
        {loading ? (
          <div className="container trip-tab-page">
            <section className="trip-overview-card" aria-busy="true" aria-label="Loading trip">
              <div className="skeleton-line skeleton-line--title" />
              <div className="skeleton-line skeleton-line--meta" />
              <div className="skeleton-line skeleton-line--body" />
            </section>
          </div>
        ) : notFound ? (
          <div className="container trip-tab-page">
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
          </div>
        ) : loadError && !snapshot ? (
          <div className="container trip-tab-page">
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
          </div>
        ) : snapshot ? (
          <>
            {hasFeedback && (
              <div
                className={`trip-feedback-host ${isPlanMode ? "trip-feedback-host--floating" : "container"}`}
                aria-live="polite"
              >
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

                {mapWriteError && (
                  <div className="inline-banner inline-banner--error" role="alert">
                    <span>{mapWriteError}</span>
                    {mapConflict && (
                      <button
                        className="btn-link"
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
                  <div className="inline-banner inline-banner--info" role="status">
                    <span>{statusMessage}</span>
                  </div>
                )}
              </div>
            )}

            {workspaceTab === "plan" && (
              <TripPlanWorkspace
                api={api}
                config={maps.config}
                configError={maps.error}
                retryConfig={maps.retry}
                snapshot={snapshot}
                days={daySlots}
                selectedDay={activeSelectedDay}
                defaultDay={defaultAddDayDate}
                selection={selection}
                locatingStop={locatingStop}
                online={online}
                busy={mutating}
                wide={wide}
                basemap={basemap}
                onToggleBasemap={handleToggleBasemap}
                feedback={mapWriteError}
                reload={mapConflict ? reloadMapChanges : undefined}
                write={writeMapChange}
                onConflict={reportMapConflict}
                onSelectDay={selectDay}
                onMapSelect={(stop, point) => {
                  setSelection({ stopId: stop.id, point });
                  if (wide) focusStopInDom(stop, false);
                }}
                onClearSelection={() => setSelection(undefined)}
                onViewStopInItinerary={(stop) => focusStopInDom(stop, true)}
                onAddStop={(dayDate) => setStopEditor({ mode: "create", defaultDayDate: dayDate })}
                onEditStop={(stop) => setStopEditor({ mode: "edit", stop })}
                onMoveUpStop={(stop) => void handleReorder(stop, -1)}
                onMoveDownStop={(stop) => void handleReorder(stop, 1)}
                onMoveDayStop={(stop) => setMovingStop(stop)}
                onDeleteStop={(stop) => {
                  setDeleteStopError(null);
                  setDeletingStop(stop);
                }}
                onLocate={locateStop}
                onEditLocation={(stop, initialLocation) => {
                  setLocatingStop(undefined);
                  setStopEditor({ mode: "edit", stop, initialLocation, showCoordinates: true });
                }}
                onAddLocation={(initialLocation, defaultDayDate) =>
                  setStopEditor({ mode: "create", initialLocation, defaultDayDate })
                }
                onAddedSavedPlace={selectDay}
              />
            )}

            {workspaceTab === "itinerary" && (
              <TripItineraryTab
                daySlots={daySlots}
                visibleSlots={visibleSlots}
                activeSelectedDay={activeSelectedDay}
                totalStops={totalStops}
                defaultAddDayDate={defaultAddDayDate}
                busy={mutating}
                selectedStopId={selection?.stopId}
                mapsConfig={maps.config}
                onSelectDay={selectDay}
                onAddStop={(dayDate) => setStopEditor({ mode: "create", defaultDayDate: dayDate })}
                onShowOnMap={showOnMap}
                onLocate={locateStop}
                onEdit={(stop) => setStopEditor({ mode: "edit", stop })}
                onMoveUp={(stop) => void handleReorder(stop, -1)}
                onMoveDown={(stop) => void handleReorder(stop, 1)}
                onMoveDay={(stop) => setMovingStop(stop)}
                onDelete={(stop) => {
                  setDeleteStopError(null);
                  setDeletingStop(stop);
                }}
              />
            )}

            {workspaceTab === "transports" && (
              <TripTransportsTab
                daySlots={daySlots}
                defaultAddDayDate={defaultAddDayDate}
                onAddTransport={(dayDate) =>
                  setStopEditor({
                    mode: "create",
                    defaultDayDate: dayDate,
                    defaultCategory: "flight",
                  })
                }
                onEditStop={(stop) => setStopEditor({ mode: "edit", stop })}
                onShowOnMap={showOnMap}
              />
            )}

            {workspaceTab === "bookings" && (
              <TripBookingsTab
                daySlots={daySlots}
                onEditStop={(stop) => setStopEditor({ mode: "edit", stop })}
                onShowOnMap={showOnMap}
              />
            )}

            {workspaceTab === "details" && (
              <TripDetailsTab
                snapshot={snapshot}
                totalStops={totalStops}
                mapsConfig={maps.config}
                basemap={basemap}
                onToggleBasemap={handleToggleBasemap}
                onEditTrip={() => setShowEditTrip(true)}
                onDeleteTrip={() => {
                  setDeleteTripError(null);
                  setShowDeleteTrip(true);
                }}
                onOpenPlan={() => setWorkspaceTab("plan")}
              />
            )}
          </>
        ) : null}
      </main>

      {showEditTrip && snapshot && (
        <TripFormModal
          mode="edit"
          initialTrip={snapshot.trip}
          mapsConfig={maps.config}
          searchBias={daySlots
            .flatMap((day) => day.stops)
            .map((stop) => coordinates(stop.location))
            .find(Boolean)}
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
          defaultCategory={stopEditor.mode === "create" ? stopEditor.defaultCategory : undefined}
          initialStop={stopEditor.mode === "edit" ? stopEditor.stop : undefined}
          initialLocation={stopEditor.initialLocation}
          revealCoordinates={stopEditor.mode === "edit" && stopEditor.showCoordinates}
          mapsConfig={maps.config}
          searchBias={
            visibleSlots
              .flatMap((day) => day.stops)
              .map((stop) => coordinates(stop.location))
              .find(Boolean) ?? coordinates(snapshot.trip.destination)
          }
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
