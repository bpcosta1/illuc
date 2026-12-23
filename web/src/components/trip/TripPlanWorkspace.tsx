import { useCallback, useId, useMemo, useRef, useState, type CSSProperties } from "react";
import iconUrl from "@assets/icon.svg";
import type { IllucApiClient } from "../../api/client";
import type {
  CalculatedRoute,
  ItineraryStop,
  MapPlaceCategory,
  MapsConfig,
  PinnedLocation,
  RouteMode,
  SavedPlace,
  SavedRoute,
  TripSnapshot,
} from "../../api/types";
import {
  formatLocalDateLong,
  formatLocalDatePill,
  formatStopSchedule,
  type TripDaySlot,
} from "../../lib/dates";
import {
  EXPLORE_CATEGORIES,
  coordinates,
  dayColors,
  mapError,
  routeKey,
  routeMatches,
  routeModes,
  travelSummary,
  useMapRequest,
  type Coordinates,
  type MapBounds,
} from "../../lib/maps";
import { ConfirmDialog } from "../ConfirmDialog";
import {
  BedIcon,
  CategoryIcon,
  ChevronDownIcon,
  ChevronLeftIcon,
  ChevronRightIcon,
  ChevronUpIcon,
  ClockIcon,
  CloseIcon,
  CompassIcon,
  EditIcon,
  MapPinIcon,
  PlusIcon,
  SearchIcon,
  ShoppingBagIcon,
  SwapDaysIcon,
  TicketIcon,
  TrainIcon,
  TrashIcon,
  TreePineIcon,
  UtensilsIcon,
} from "../Icons";
import { Modal } from "../Modal";
import { Attribution } from "../maps/Attribution";
import { DayRoutes, type RouteState, type TripWrite } from "../maps/DayRoutes";
import { ExplorePlaces } from "../maps/ExplorePlaces";
import { LocationSearch } from "../maps/LocationSearch";
import {
  MapCanvas,
  type CameraPadding,
  type MapCanvasControls,
  type MapLines,
  type MapPin,
} from "../maps/MapCanvas";
import { PlaceEditor } from "../maps/PlaceEditor";

export interface TripPlanWorkspaceProps {
  api: IllucApiClient;
  config?: MapsConfig;
  configError?: string;
  retryConfig: () => void;
  snapshot: TripSnapshot;
  days: TripDaySlot[];
  selectedDay: string;
  defaultDay: string;
  selection?: { stopId: string; point: Coordinates };
  locatingStop?: ItineraryStop;
  online: boolean;
  busy: boolean;
  wide: boolean;
  basemap: boolean;
  onToggleBasemap: () => void;
  feedback?: string;
  reload?: () => Promise<TripSnapshot | null>;
  write: TripWrite;
  onConflict: () => void;
  onSelectDay: (day: string) => void;
  onMapSelect: (stop: ItineraryStop, point: Coordinates) => void;
  onClearSelection: () => void;
  onViewStopInItinerary: (stop: ItineraryStop) => void;
  onAddStop: (dayDate: string) => void;
  onEditStop: (stop: ItineraryStop) => void;
  onMoveUpStop: (stop: ItineraryStop) => void;
  onMoveDownStop: (stop: ItineraryStop) => void;
  onMoveDayStop: (stop: ItineraryStop) => void;
  onDeleteStop: (stop: ItineraryStop) => void;
  onLocate: (stop?: ItineraryStop) => void;
  onEditLocation: (stop: ItineraryStop, location?: PinnedLocation) => void;
  onAddLocation: (location: PinnedLocation, dayDate: string) => void;
  onAddedSavedPlace: (day: string) => void;
}

type LeftTab = "days" | "routes";
type RightTab = "places" | "explore";
type MobileSheet = "map" | "days" | "places" | "routes";
type EditPlace = { point: Coordinates | null; place?: SavedPlace; revision: number };

const noPlaces: SavedPlace[] = [];
const noRoutes: SavedRoute[] = [];

function visibleStops(days: TripDaySlot[], selectedDay: string) {
  return selectedDay === "all" ? days : days.filter((day) => day.date === selectedDay);
}

function line(points: number[][], color: string, dashed: boolean): MapLines["features"][number] {
  let previous = points[0]![0]!;
  const wrapped = points.map(([longitude, latitude]) => {
    previous = longitude! + Math.round((previous - longitude!) / 360) * 360;
    return [previous, latitude!];
  });
  return {
    type: "Feature",
    geometry: { type: "LineString", coordinates: wrapped },
    properties: { color, dashed },
  };
}

function ExploreCategoryIcon({ category }: { category: MapPlaceCategory }) {
  switch (category) {
    case "sights":
      return <CompassIcon size={15} />;
    case "food":
      return <UtensilsIcon size={15} />;
    case "outdoors":
      return <TreePineIcon size={15} />;
    case "lodging":
      return <BedIcon size={15} />;
    case "shopping":
      return <ShoppingBagIcon size={15} />;
    case "transport":
      return <TrainIcon size={15} />;
  }
}

export function TripPlanWorkspace({
  api,
  config,
  configError,
  retryConfig,
  snapshot,
  days,
  selectedDay,
  defaultDay,
  selection,
  locatingStop,
  online,
  busy,
  wide,
  basemap,
  onToggleBasemap,
  feedback,
  reload,
  write,
  onConflict,
  onSelectDay,
  onMapSelect,
  onClearSelection,
  onViewStopInItinerary,
  onAddStop,
  onEditStop,
  onMoveUpStop,
  onMoveDownStop,
  onMoveDayStop,
  onDeleteStop,
  onLocate,
  onEditLocation,
  onAddLocation,
  onAddedSavedPlace,
}: TripPlanWorkspaceProps) {
  const request = useMapRequest();
  const dayFieldId = useId();
  const savedFilterId = useId();
  const mapControlsRef = useRef<MapCanvasControls | null>(null);

  const [leftOpen, setLeftOpen] = useState(true);
  const [rightOpen, setRightOpen] = useState(true);
  const [leftTab, setLeftTab] = useState<LeftTab>("days");
  const [rightTab, setRightTab] = useState<RightTab>("places");
  const [mobileSheet, setMobileSheet] = useState<MobileSheet>("map");
  const [collapsedDays, setCollapsedDays] = useState<Set<string>>(() => new Set());

  const [exploreCategory, setExploreCategory] = useState<MapPlaceCategory>("sights");
  const [savedFilter, setSavedFilter] = useState("");

  const [mode, setMode] = useState<RouteMode>("walking");
  const [calculated, setCalculated] = useState<RouteState>();
  const [bounds, setBounds] = useState<MapBounds | null>(null);
  const [mapPhase, setMapPhase] = useState<"loading" | "ready" | "failed">("loading");
  const [pinMode, setPinMode] = useState(false);

  const [selectedPlace, setSelectedPlace] = useState<{
    location: PinnedLocation;
    savedPlaceId?: string;
    selection: TripPlanWorkspaceProps["selection"];
  }>();
  const place = selectedPlace?.selection === selection ? selectedPlace?.location : undefined;
  const placeSavedId = selectedPlace?.selection === selection ? selectedPlace?.savedPlaceId : undefined;
  const placeFocus = useMemo(
    () => (place ? { point: [place.longitude, place.latitude] as Coordinates } : undefined),
    [place],
  );

  function setPlace(location?: PinnedLocation, savedPlaceId?: string) {
    setSelectedPlace(location ? { location, savedPlaceId, selection } : undefined);
  }

  const [placeStatus, setPlaceStatus] = useState("");
  const [lookingUpAddress, setLookingUpAddress] = useState(false);
  const [edit, setEdit] = useState<EditPlace>();
  const [addingSaved, setAddingSaved] = useState<SavedPlace>();
  const [targetDay, setTargetDay] = useState(defaultDay);
  const [deleting, setDeleting] = useState<{ place?: SavedPlace; route?: SavedRoute; revision: number }>();
  const [savedRouteView, setSavedRouteView] = useState<{
    routeId: string;
    selection: TripPlanWorkspaceProps["selection"];
  }>();
  const openedRoute = savedRouteView?.selection === selection ? savedRouteView?.routeId : undefined;
  const [retryMap, setRetryMap] = useState(0);
  const [reloadPending, setReloadPending] = useState(false);
  const [editorMessage, setEditorMessage] = useState("");

  const capabilities = config?.capabilities;
  const style = config?.style;
  const usableStyle = style?.mode !== "disabled" && Boolean(style?.url);
  const mapVisible = usableStyle && basemap;
  const visibleBounds = mapVisible ? bounds : null;
  const savedPlaces = snapshot.savedPlaces ?? noPlaces;
  const savedRoutes = snapshot.savedRoutes ?? noRoutes;

  const day = days.find((item) => item.date === selectedDay) ?? (days.length === 1 ? days[0] : undefined);
  const shownDays = useMemo(() => visibleStops(days, selectedDay), [days, selectedDay]);
  const totalStops = useMemo(() => days.reduce((sum, slot) => sum + slot.stops.length, 0), [days]);

  const savedRoute = savedRoutes.find((item) => day && routeMatches(item, mode, day.stops));
  const liveRoute = calculated?.key === routeKey(day, mode) ? calculated?.route : undefined;
  const route = liveRoute ?? savedRoute?.route;
  const archive = savedRoutes.find((item) => item.id === openedRoute);

  const destination = coordinates(snapshot.trip.destination);
  const bias =
    day?.stops.map((stop) => coordinates(stop.location)).find(Boolean) ??
    days.flatMap((item) => item.stops).map((stop) => coordinates(stop.location)).find(Boolean) ??
    destination ??
    coordinates(savedPlaces[0]?.location);

  const selectedStop = days
    .flatMap((item) => item.stops)
    .find((stop) => stop.id === selection?.stopId && (selectedDay === "all" || stop.dayDate === selectedDay));

  const selectedSavedPlace = placeSavedId
    ? savedPlaces.find((item) => item.id === placeSavedId)
    : undefined;

  const inspectorOpen = Boolean(!archive && (place || selectedStop));

  const filteredSavedPlaces = useMemo(() => {
    const query = savedFilter.trim().toLowerCase();
    if (!query) return savedPlaces;
    return savedPlaces.filter(
      (item) =>
        item.location.name.toLowerCase().includes(query) ||
        (item.location.address?.toLowerCase().includes(query) ?? false) ||
        (item.notes?.toLowerCase().includes(query) ?? false),
    );
  }, [savedPlaces, savedFilter]);

  const cameraPadding = useMemo<CameraPadding>(() => {
    if (!wide) {
      return {
        top: 76,
        bottom: inspectorOpen ? 196 : 84,
        left: 36,
        right: 36,
      };
    }
    return {
      top: 84,
      bottom: inspectorOpen ? 188 : 56,
      left: leftOpen ? 372 : 108,
      right: rightOpen ? 352 : 108,
    };
  }, [wide, leftOpen, rightOpen, inspectorOpen]);

  const stageStyle = useMemo(
    () =>
      ({
        "--map-inset-left": wide ? (leftOpen ? "364px" : "12px") : "12px",
        "--map-inset-right": wide ? (rightOpen ? "344px" : "12px") : "12px",
        "--map-zoom-top": wide && !rightOpen ? "66px" : "12px",
      }) as CSSProperties,
    [wide, leftOpen, rightOpen],
  );

  const pins = useMemo(() => {
    if (archive) {
      return archive.waypoints.map((point, index) => ({
        id: `archive:${index}`,
        title: `Waypoint ${index + 1}`,
        label: String(index + 1),
        position: [point.longitude, point.latitude] as Coordinates,
        color: dayColors[0]!,
      }));
    }
    const list: MapPin[] = [];
    for (const [dayIndex, slot] of days.entries()) {
      if (selectedDay !== "all" && slot.date !== selectedDay) continue;
      for (const [index, stop] of slot.stops.entries()) {
        const primary = coordinates(stop.location);
        const arrival = coordinates(stop.arrivalLocation);
        const color = dayColors[dayIndex % dayColors.length]!;
        if (primary) list.push({ id: stop.id, title: stop.title, position: primary, label: String(index + 1), color });
        if (arrival) {
          list.push({
            id: `${stop.id}:arrival`,
            title: `${stop.title} arrival`,
            position: arrival,
            label: `${index + 1}${primary ? "b" : ""}`,
            color,
          });
        }
      }
    }
    if (rightTab === "places") {
      for (const saved of savedPlaces) {
        list.push({
          id: `saved:${saved.id}`,
          title: saved.location.name,
          position: [saved.location.longitude, saved.location.latitude],
          label: "★",
          color: "#805716",
        });
      }
    }
    if (place && !placeSavedId) {
      list.push({
        id: "place",
        title: place.name,
        position: [place.longitude, place.latitude],
        label: "•",
        color: "#805716",
      });
    }
    if (edit?.point && !edit.place) {
      list.push({ id: "draft", title: "New pin", position: edit.point, label: "+", color: "#805716" });
    }
    return list;
  }, [archive, days, selectedDay, rightTab, savedPlaces, place, placeSavedId, edit]);

  const lines = useMemo<MapLines>(() => {
    const features: MapLines["features"] = [];
    function addRoute(value: CalculatedRoute, color: string) {
      for (const points of value.geometry.coordinates) {
        if (points.length >= 2) features.push(line(points, color, false));
      }
    }

    if (archive) {
      addRoute(archive.route, dayColors[0]!);
    } else {
      for (const slot of shownDays) {
        const color = dayColors[days.indexOf(slot) % dayColors.length]!;
        const routed =
          (slot === day ? route : undefined) ??
          savedRoutes.find((item) => routeMatches(item, mode, slot.stops))?.route;
        if (routed) {
          addRoute(routed, color);
        } else {
          for (const [index, stop] of slot.stops.entries()) {
            const from = coordinates(stop.location);
            const to = coordinates(slot.stops[index + 1]?.location);
            if (from && to) features.push(line([from, to], color, true));
          }
        }
      }
    }
    return { type: "FeatureCollection", features };
  }, [archive, shownDays, days, day, route, savedRoutes, mode]);

  const hasConnectors = lines.features.some((feature) => feature.properties.dashed);

  const handlePhaseChange = useCallback((next: "loading" | "ready" | "failed") => {
    setMapPhase(next);
  }, []);

  function choosePlace(location: PinnedLocation) {
    setPlace(location);
    setPlaceStatus("");
    setLookingUpAddress(false);
    setSavedRouteView(undefined);
    request.cancel();
    if (!wide) setMobileSheet("map");
    if (locatingStop) {
      onEditLocation(locatingStop, location);
      setPlace(undefined);
      return;
    }
    const sourceId = location.metadata?.sourceId;
    if (!capabilities?.placeDetails || !sourceId || !online) return;
    setPlaceStatus("Loading place details...");
    void request.run(
      (signal) => api.getMapPlaceDetail(sourceId, signal),
      (result) => {
        setPlace(result);
        setPlaceStatus("");
      },
      (error) => setPlaceStatus(mapError(error)),
    );
  }

  function selectMapPoi(location: PinnedLocation) {
    request.cancel();
    setPlaceStatus("");
    setLookingUpAddress(false);
    if (locatingStop) {
      onEditLocation(locatingStop, location);
      setPlace(undefined);
      setPinMode(false);
      return;
    }
    onClearSelection();
    setSavedRouteView(undefined);
    setSelectedPlace({ location, savedPlaceId: undefined, selection: undefined });
    if (!wide) setMobileSheet("map");
  }

  function handleMapBackgroundClick() {
    if (pinMode || locatingStop) return;
    if (place) {
      request.cancel();
      setPlaceStatus("");
      setLookingUpAddress(false);
      setPlace(undefined);
    }
  }

  function lookupPlaceAddress() {
    if (!place || !capabilities?.reverseGeocoding || !online || lookingUpAddress) return;
    setLookingUpAddress(true);
    setPlaceStatus("Looking up address...");
    const current = place;
    const currentSavedId = placeSavedId;
    void request.run(
      (signal) =>
        api.reverseMapLocation(
          { latitude: current.latitude, longitude: current.longitude, limit: 1 },
          signal,
        ),
      ({ results }) => {
        const match = results[0];
        const resolvedAddress = match?.address ?? match?.name;
        if (match && resolvedAddress) {
          const mergedAttribution = Array.from(
            new Set([
              ...(current.metadata?.attribution ?? []),
              ...(match.metadata?.attribution ?? []),
            ]),
          );
          setPlace(
            {
              ...current,
              address: resolvedAddress,
              metadata: {
                ...match.metadata,
                ...current.metadata,
                timeZone: current.metadata?.timeZone ?? match.metadata?.timeZone,
                attribution: mergedAttribution.length ? mergedAttribution : undefined,
              },
            },
            currentSavedId,
          );
          setPlaceStatus("");
        } else {
          setPlaceStatus("No address found at these coordinates.");
        }
        setLookingUpAddress(false);
      },
      (error) => {
        setPlaceStatus(mapError(error));
        setLookingUpAddress(false);
      },
    );
  }

  function dropPin(point: Coordinates) {
    if (locatingStop) {
      onEditLocation(locatingStop, {
        name: locatingStop.location?.name ?? locatingStop.title,
        address: locatingStop.location?.metadata ? undefined : locatingStop.location?.address ?? undefined,
        latitude: point[1],
        longitude: point[0],
      });
    } else {
      setPlace(undefined);
      setEdit({ point, revision: snapshot.trip.revision });
    }
    setPinMode(false);
  }

  function selectPin(id: string) {
    if (id.startsWith("saved:")) {
      const saved = savedPlaces.find((item) => item.id === id.slice(6));
      if (saved) {
        setPlace(saved.location, saved.id);
        setPlaceStatus("");
        setSavedRouteView(undefined);
        request.cancel();
        if (!wide) setMobileSheet("map");
      }
      return;
    }
    const stop = shownDays
      .flatMap((item) => item.stops)
      .find((item) => item.id === id || `${item.id}:arrival` === id);
    const pin = pins.find((item) => item.id === id);
    if (!stop || !pin) return;
    request.cancel();
    setPlace(undefined);
    setSavedRouteView(undefined);
    onMapSelect(stop, pin.position);
  }

  function toggleDayCollapsed(date: string) {
    setCollapsedDays((prev) => {
      const next = new Set(prev);
      if (next.has(date)) next.delete(date);
      else next.add(date);
      return next;
    });
  }

  function openExploreCategory(category: MapPlaceCategory) {
    setExploreCategory(category);
    setRightTab("explore");
    if (wide) setRightOpen(true);
    else setMobileSheet("places");
  }

  function reloadEditor() {
    if (!reload || reloadPending) return;
    setReloadPending(true);
    void reload()
      .then((latest) => {
        if (!latest) return;
        if (edit?.place && !latest.savedPlaces?.some((item) => item.id === edit.place?.id)) {
          setEditorMessage("This saved place was deleted. Close the editor to return to the collection.");
          return;
        }
        if (edit) setEdit({ ...edit, revision: latest.trip.revision });
        setEditorMessage("Latest trip loaded. Review your draft before saving.");
      })
      .finally(() => setReloadPending(false));
  }

  const modalFeedback = (
    <>
      {feedback && (
        <p className="field-error" role="alert">
          {feedback}
        </p>
      )}
      {reload && (
        <button
          className="btn btn-secondary btn-compact"
          type="button"
          disabled={reloadPending}
          onClick={reloadEditor}
        >
          Reload latest and keep draft
        </button>
      )}
      {editorMessage && (
        <p className="field-hint" role="status">
          {editorMessage}
        </p>
      )}
    </>
  );

  const searchEnabled = Boolean(online && (capabilities?.geocoding || capabilities?.autocomplete));

  const renderDaysContent = () => (
    <div className="plan-panel-scroll">
      {days.length > 0 && (
        <nav className="plan-day-chips" aria-label="Filter itinerary by day">
          <button
            type="button"
            className={`plan-day-chip ${selectedDay === "all" ? "plan-day-chip--active" : ""}`}
            aria-current={selectedDay === "all" ? "page" : undefined}
            onClick={() => onSelectDay("all")}
          >
            <span>All days</span>
            <span className="plan-day-chip-count tabular">{totalStops}</span>
          </button>
          {days.map((slot, idx) => {
            const pill = formatLocalDatePill(slot.date);
            const active = selectedDay === slot.date;
            return (
              <button
                key={slot.date}
                type="button"
                className={`plan-day-chip ${active ? "plan-day-chip--active" : ""}`}
                aria-current={active ? "page" : undefined}
                onClick={() => onSelectDay(slot.date)}
              >
                <i
                  className="day-color-dot"
                  aria-hidden="true"
                  style={{ backgroundColor: dayColors[idx % dayColors.length] }}
                />
                <span className="tabular">{slot.dayNumber ? `Day ${slot.dayNumber}` : pill.monthDay}</span>
                <span className="plan-day-chip-count tabular">{slot.stops.length}</span>
              </button>
            );
          })}
        </nav>
      )}

      {days.length === 0 ? (
        <div className="plan-empty-card">
          <img src={iconUrl} alt="" width={40} height={40} className="empty-journal-icon" />
          <h2 className="plan-empty-title">No stops yet</h2>
          <p className="muted-copy">
            Add your first flight, hotel, meal, or activity, or set trip dates in Edit trip.
          </p>
          <button
            type="button"
            className="btn btn-primary btn-compact"
            onClick={() => onAddStop(defaultDay)}
          >
            <PlusIcon size={16} />
            <span>Add stop</span>
          </button>
        </div>
      ) : (
        <div className="plan-day-cards">
          {shownDays.map((slot) => {
            const dayIndex = days.indexOf(slot);
            const color = dayColors[dayIndex % dayColors.length]!;
            const isCollapsed = collapsedDays.has(slot.date);
            const longDate = formatLocalDateLong(slot.date);
            return (
              <section
                key={slot.date}
                className="plan-day-card"
                aria-labelledby={`plan-day-heading-${slot.date}`}
              >
                <div className="plan-day-card-header">
                  <button
                    type="button"
                    className="plan-day-card-toggle"
                    aria-expanded={!isCollapsed}
                    onClick={() => toggleDayCollapsed(slot.date)}
                  >
                    <span className="plan-day-badge tabular" style={{ backgroundColor: color }}>
                      {slot.dayNumber ? `Day ${slot.dayNumber}` : formatLocalDatePill(slot.date).weekday}
                    </span>
                    <span id={`plan-day-heading-${slot.date}`} className="plan-day-date tabular">
                      {longDate}
                    </span>
                    {isCollapsed ? <ChevronRightIcon size={16} /> : <ChevronDownIcon size={16} />}
                  </button>
                  <button
                    type="button"
                    className="plan-day-quick-add"
                    onClick={() => onAddStop(slot.date)}
                    aria-label={`Add stop on ${longDate}`}
                    title={`Add stop on ${longDate}`}
                  >
                    <PlusIcon size={16} />
                  </button>
                </div>

                {!isCollapsed && (
                  <div className="plan-day-card-body">
                    {slot.stops.length === 0 ? (
                      <p className="plan-day-empty">No stops planned for this day yet.</p>
                    ) : (
                      <ol className="plan-stop-list">
                        {slot.stops.map((stop, idx) => {
                          const schedule = formatStopSchedule(stop.dayDate, stop.start, stop.end);
                          const point = coordinates(stop.location) ?? coordinates(stop.arrivalLocation);
                          const isSelected = selection?.stopId === stop.id;
                          return (
                            <li
                              key={stop.id}
                              id={`itinerary-stop-${stop.id}`}
                              tabIndex={-1}
                              className={`plan-stop-row ${isSelected ? "plan-stop-row--selected" : ""}`}
                            >
                              <button
                                type="button"
                                className="plan-stop-main"
                                aria-pressed={isSelected}
                                onClick={() => {
                                  if (point) {
                                    setPlace(undefined);
                                    setSavedRouteView(undefined);
                                    onMapSelect(stop, point);
                                    if (!wide) setMobileSheet("map");
                                  } else {
                                    onEditStop(stop);
                                  }
                                }}
                              >
                                <span
                                  className="plan-stop-pin tabular"
                                  style={point ? { backgroundColor: color } : undefined}
                                >
                                  {point ? idx + 1 : <CategoryIcon category={stop.category} size={13} />}
                                </span>
                                <span className="plan-stop-info">
                                  <span className="plan-stop-title-row">
                                    <strong className="plan-stop-title">{stop.title}</strong>
                                    {schedule.dayOffsetBadge && (
                                      <span className="plan-mini-pill plan-mini-pill--sunset tabular">
                                        {schedule.dayOffsetBadge}
                                      </span>
                                    )}
                                  </span>
                                  {(schedule.startText || schedule.endText) && (
                                    <span className="plan-stop-meta tabular">
                                      <ClockIcon size={12} />
                                      <span>
                                        {[schedule.startText, schedule.endText].filter(Boolean).join(" - ")}
                                      </span>
                                    </span>
                                  )}
                                  {stop.location?.name &&
                                    (stop.arrivalLocation?.name ||
                                      stop.location.name !== stop.title ||
                                      stop.location.address) && (
                                    <span className="plan-stop-meta">
                                      <MapPinIcon size={12} />
                                      <span>
                                        {stop.arrivalLocation?.name
                                          ? `${stop.location.name} -> ${stop.arrivalLocation.name}`
                                          : stop.location.name !== stop.title
                                            ? stop.location.name
                                            : stop.location.address}
                                      </span>
                                    </span>
                                  )}
                                  {stop.bookings.length > 0 && (
                                    <span className="plan-stop-bookings">
                                      <TicketIcon size={12} />
                                      <code className="tabular">{stop.bookings[0]!.referenceCode}</code>
                                      {stop.bookings.length > 1 && (
                                        <span>+{stop.bookings.length - 1}</span>
                                      )}
                                    </span>
                                  )}
                                </span>
                              </button>

                              <div
                                className="plan-stop-actions"
                                role="group"
                                aria-label={`Actions for ${stop.title}`}
                              >
                                <button
                                  type="button"
                                  className="plan-icon-btn"
                                  disabled={busy || idx === 0}
                                  onClick={() => onMoveUpStop(stop)}
                                  aria-label={`Move ${stop.title} up`}
                                  title="Move up"
                                >
                                  <ChevronUpIcon size={14} />
                                </button>
                                <button
                                  type="button"
                                  className="plan-icon-btn"
                                  disabled={busy || idx >= slot.stops.length - 1}
                                  onClick={() => onMoveDownStop(stop)}
                                  aria-label={`Move ${stop.title} down`}
                                  title="Move down"
                                >
                                  <ChevronDownIcon size={14} />
                                </button>
                                <button
                                  type="button"
                                  className="plan-icon-btn"
                                  disabled={busy}
                                  onClick={() => onMoveDayStop(stop)}
                                  aria-label={`Move ${stop.title} to another day`}
                                  title="Move day"
                                >
                                  <SwapDaysIcon size={14} />
                                </button>
                                <button
                                  type="button"
                                  className="plan-icon-btn"
                                  disabled={busy}
                                  onClick={() => onEditStop(stop)}
                                  aria-label={`Edit ${stop.title}`}
                                  title="Edit stop"
                                >
                                  <EditIcon size={14} />
                                </button>
                                <button
                                  type="button"
                                  className="plan-icon-btn plan-icon-btn--danger"
                                  disabled={busy}
                                  onClick={() => onDeleteStop(stop)}
                                  aria-label={`Delete ${stop.title}`}
                                  title="Delete stop"
                                >
                                  <TrashIcon size={14} />
                                </button>
                              </div>
                            </li>
                          );
                        })}
                      </ol>
                    )}

                    <button
                      type="button"
                      className="plan-add-day-stop"
                      onClick={() => onAddStop(slot.date)}
                    >
                      <PlusIcon size={14} />
                      <span>Add stop to this day</span>
                    </button>
                  </div>
                )}
              </section>
            );
          })}
        </div>
      )}
    </div>
  );

  const renderRoutesContent = () => (
    <div className="plan-panel-scroll">
      {days.length > 1 && (
        <div className="plan-day-chips" role="group" aria-label="Select day for routing">
          {days.map((slot, idx) => {
            const pill = formatLocalDatePill(slot.date);
            const active = day?.date === slot.date;
            return (
              <button
                key={slot.date}
                type="button"
                className={`plan-day-chip ${active ? "plan-day-chip--active" : ""}`}
                aria-pressed={active}
                onClick={() => onSelectDay(slot.date)}
              >
                <i
                  className="day-color-dot"
                  aria-hidden="true"
                  style={{ backgroundColor: dayColors[idx % dayColors.length] }}
                />
                <span className="tabular">{slot.dayNumber ? `Day ${slot.dayNumber}` : pill.monthDay}</span>
              </button>
            );
          })}
        </div>
      )}

      <div className="plan-card-surface">
        <DayRoutes
          key={day?.date ?? "all"}
          api={api}
          capabilities={capabilities}
          snapshot={snapshot}
          day={day}
          mode={mode}
          onMode={setMode}
          calculated={calculated}
          onCalculated={setCalculated}
          route={route}
          saved={savedRoute}
          feedback={modalFeedback}
          busy={busy}
          online={online}
          write={write}
          onConflict={onConflict}
        />
      </div>

      <section className="plan-card-surface map-panel" aria-label="Saved routes">
        <div className="map-panel-heading">
          <h3>Saved routes</h3>
          <span className="tabular">{savedRoutes.length}</span>
        </div>
        {!savedRoutes.length ? (
          <p className="field-hint">Saved day routes will appear here.</p>
        ) : (
          <ul className="saved-map-list">
            {savedRoutes.map((saved) => (
              <li key={saved.id}>
                <strong>{saved.name}</strong>
                <p className="field-hint">
                  {routeModes[saved.mode]} · {travelSummary(saved.route)}
                </p>
                <Attribution labels={saved.route.attribution} />
                <div className="map-action-row">
                  <button
                    className="btn btn-secondary btn-compact"
                    type="button"
                    aria-pressed={openedRoute === saved.id}
                    onClick={() => {
                      setSavedRouteView(
                        openedRoute === saved.id ? undefined : { routeId: saved.id, selection },
                      );
                      setPlace(undefined);
                      if (!wide && openedRoute !== saved.id) setMobileSheet("map");
                    }}
                  >
                    {openedRoute === saved.id ? "Close saved route" : "View saved route"}
                  </button>
                  <button
                    className="btn btn-ghost-danger btn-compact"
                    type="button"
                    onClick={() => setDeleting({ route: saved, revision: snapshot.trip.revision })}
                  >
                    Delete route
                  </button>
                </div>
                {openedRoute === saved.id && (
                  <p className="field-hint">Showing the route as saved.</p>
                )}
              </li>
            ))}
          </ul>
        )}
      </section>
    </div>
  );

  const renderPlacesPanelContent = () => (
    <div className="plan-panel-scroll">
      <div className="plan-right-controls">
        {!archive && (capabilities?.manualPins || capabilities?.savedPlaces) && !locatingStop && (
          <div className="plan-right-btn-row">
            <button
              type="button"
              className="btn btn-primary btn-compact"
              onClick={() => {
                if (mapVisible && mapPhase === "ready" && capabilities?.manualPins) {
                  setPinMode(true);
                  if (!wide) setMobileSheet("map");
                } else {
                  setPlace(undefined);
                  setEdit({ point: bias ?? null, revision: snapshot.trip.revision });
                }
              }}
            >
              <PlusIcon size={15} />
              <span>New place</span>
            </button>
            <button
              type="button"
              className="btn btn-secondary btn-compact"
              onClick={() => {
                setPlace(undefined);
                setEdit({ point: bias ?? null, revision: snapshot.trip.revision });
              }}
            >
              Enter coordinates
            </button>
          </div>
        )}

        {!!configError && (
          <button
            className="btn btn-secondary btn-compact"
            type="button"
            onClick={retryConfig}
          >
            Retry map settings
          </button>
        )}

        {searchEnabled ? (
          <LocationSearch
            api={api}
            capabilities={capabilities}
            bias={bias}
            onSelect={choosePlace}
            label="Find a destination or place"
          />
        ) : (
          <div className="place-search">
            <label className="sr-only" htmlFor={savedFilterId}>
              Filter saved places
            </label>
            <div className="plan-filter-input-wrap">
              <SearchIcon size={15} />
              <input
                id={savedFilterId}
                type="search"
                className="input plan-filter-input"
                placeholder="Filter saved places"
                value={savedFilter}
                onChange={(event) => setSavedFilter(event.target.value)}
              />
            </div>
          </div>
        )}
      </div>

      {rightTab === "places" ? (
        <>
          <section className="plan-card-surface map-panel" aria-label="Saved places">
            <div className="map-panel-heading">
              <h3>Saved places</h3>
              <span className="tabular">{savedPlaces.length}</span>
            </div>
            {!savedPlaces.length ? (
              <p className="field-hint">
                Save places from a pin or search result to collect ideas for this trip.
              </p>
            ) : !filteredSavedPlaces.length ? (
              <p className="field-hint">No saved places match "{savedFilter.trim()}".</p>
            ) : (
              <ul className="saved-map-list">
                {filteredSavedPlaces.map((saved) => (
                  <li key={saved.id}>
                    <button
                      type="button"
                      className="place-result"
                      onClick={() => selectPin(`saved:${saved.id}`)}
                    >
                      <strong>{saved.location.name}</strong>
                      {saved.location.address && <span>{saved.location.address}</span>}
                    </button>
                    {saved.notes && <p className="field-hint">{saved.notes}</p>}
                    <Attribution labels={saved.location.metadata?.attribution} />
                    <div className="map-action-row">
                      <button
                        className="btn btn-secondary btn-compact"
                        type="button"
                        onClick={() => {
                          setTargetDay(defaultDay);
                          setAddingSaved(saved);
                        }}
                      >
                        Add to day
                      </button>
                      <button
                        className="btn btn-secondary btn-compact"
                        type="button"
                        onClick={() =>
                          setEdit({
                            point: [saved.location.longitude, saved.location.latitude],
                            place: saved,
                            revision: snapshot.trip.revision,
                          })
                        }
                      >
                        Edit place
                      </button>
                      <button
                        className="btn btn-ghost-danger btn-compact"
                        type="button"
                        onClick={() =>
                          setDeleting({ place: saved, revision: snapshot.trip.revision })
                        }
                      >
                        Delete place
                      </button>
                    </div>
                  </li>
                ))}
              </ul>
            )}
          </section>

          {savedRoutes.length > 0 && (
            <section className="plan-card-surface map-panel" aria-label="Saved routes summary">
              <div className="map-panel-heading">
                <h3>Saved routes</h3>
                <button
                  type="button"
                  className="btn-link"
                  onClick={() => {
                    setLeftTab("routes");
                    if (wide) setLeftOpen(true);
                    else setMobileSheet("routes");
                  }}
                >
                  Open Routes
                </button>
              </div>
              <p className="field-hint">
                {savedRoutes.length} saved {savedRoutes.length === 1 ? "route" : "routes"} ready on the Routes tab.
              </p>
            </section>
          )}

          <details className="plan-card-surface map-privacy">
            <summary>Map privacy and settings</summary>
            <p>
              Basemap requests share your IP address and visible map area with the tile host.
              Searches share your query or area with the configured provider. Routing shares stop
              coordinates.
            </p>
            {usableStyle && (
              <button
                type="button"
                className="btn btn-secondary btn-compact"
                onClick={() => {
                  setBounds(null);
                  setPinMode(false);
                  onToggleBasemap();
                }}
              >
                {basemap ? "Hide basemap" : "Show basemap"}
              </button>
            )}
          </details>
        </>
      ) : (
        <div className="plan-card-surface">
          <ExplorePlaces
            api={api}
            capabilities={capabilities}
            bounds={visibleBounds}
            bias={bias}
            online={online}
            onSelect={choosePlace}
            category={exploreCategory}
            onCategoryChange={setExploreCategory}
          />
        </div>
      )}
    </div>
  );

  const selectedStopSchedule = selectedStop
    ? formatStopSchedule(selectedStop.dayDate, selectedStop.start, selectedStop.end)
    : null;

  return (
    <section className="plan-stage" aria-label="Trip map planner" style={stageStyle}>
      {/* Full-bleed Map Layer */}
      <div className="plan-map-layer">
        {mapVisible ? (
          <MapCanvas
            key={`${style!.url}:${retryMap}`}
            styleUrl={style!.url!}
            pins={pins}
            lines={lines}
            initialCenter={destination}
            cameraPadding={cameraPadding}
            hideBuiltInActions
            controlsRef={mapControlsRef}
            onPhaseChange={handlePhaseChange}
            fitKey={`${selectedDay}:${archive?.id ?? ""}:${rightTab === "places"}:${pins.length > 0}:${route ? mode : ""}`}
            selected={
              place
                ? placeSavedId
                  ? `saved:${placeSavedId}`
                  : "place"
                : selection
                  ? pins.find(
                      (pin) =>
                        (pin.id === selection.stopId || pin.id === `${selection.stopId}:arrival`) &&
                        pin.position[0] === selection.point[0] &&
                        pin.position[1] === selection.point[1],
                    )?.id
                  : undefined
            }
            focus={archive ? undefined : placeFocus ?? selection}
            pinMode={pinMode || Boolean(locatingStop)}
            selectPoiInPinMode={Boolean(locatingStop)}
            basemapAttribution={style?.attribution}
            onPin={dropPin}
            onSelect={selectPin}
            onSelectMapPoi={selectMapPoi}
            onBackgroundClick={handleMapBackgroundClick}
            onViewport={setBounds}
            onRetry={() => setRetryMap((value) => value + 1)}
          />
        ) : (
          <div className="map-fallback plan-map-fallback-center" role="status">
            <MapPinIcon size={28} />
            <span>
              {configError
                ? "Map settings could not be loaded."
                : !config
                  ? "Loading map settings..."
                  : !usableStyle
                    ? "Basemap disabled on this server."
                    : "Basemap hidden."}
            </span>
          </div>
        )}

        {/* Map caption / custom style attribution & direct connector legend */}
        {mapVisible && (hasConnectors || style?.mode === "custom") && (
          <div className="plan-map-caption">
            {hasConnectors && (
              <span className="route-legend">
                <span /> Direct connections
              </span>
            )}
            {style?.mode === "custom" && <Attribution labels={style.attribution} />}
          </div>
        )}
      </div>

      {/* Center Top Floating Bar */}
      <div className="plan-top-bar-slot">
        {mapVisible && mapPhase === "ready" && (
          <div className="plan-top-bar" role="toolbar" aria-label="Map actions">
            <button
              type="button"
              className="plan-top-pill-btn"
              disabled={!pins.length}
              onClick={() => mapControlsRef.current?.fitPins()}
            >
              Fit pins
            </button>
            {!archive && capabilities?.manualPins && !locatingStop && (
              <button
                type="button"
                className="plan-top-pill-btn"
                aria-pressed={pinMode}
                onClick={() => setPinMode((prev) => !prev)}
              >
                <MapPinIcon size={15} />
                <span>{pinMode ? "Cancel pin" : "Drop pin"}</span>
              </button>
            )}
            {capabilities?.places && (
              <div className="plan-top-categories" role="group" aria-label="Explore categories">
                {(Object.keys(EXPLORE_CATEGORIES) as MapPlaceCategory[]).map((cat) => (
                  <button
                    key={cat}
                    type="button"
                    className="plan-top-cat-btn"
                    aria-label={EXPLORE_CATEGORIES[cat]}
                    title={EXPLORE_CATEGORIES[cat]}
                    aria-pressed={rightOpen && rightTab === "explore" && exploreCategory === cat}
                    onClick={() => openExploreCategory(cat)}
                  >
                    <ExploreCategoryIcon category={cat} />
                  </button>
                ))}
              </div>
            )}
          </div>
        )}

        {locatingStop && (
          <div className="plan-instruction-pill" role="status">
            <strong>Set location for {locatingStop.title}</strong>
            <span>Click the map or search for a place.</span>
            <div className="plan-instruction-actions">
              {mapVisible && mapPhase === "ready" && (
                <button
                  type="button"
                  className="btn btn-primary btn-compact"
                  onClick={() => {
                    const center = mapControlsRef.current?.getCenter();
                    if (center) dropPin(center);
                  }}
                >
                  Pin map center
                </button>
              )}
              <button
                type="button"
                className="btn btn-secondary btn-compact"
                onClick={() => onEditLocation(locatingStop)}
              >
                Edit coordinates manually
              </button>
              <button
                type="button"
                className="btn-link"
                onClick={() => onLocate()}
              >
                Cancel
              </button>
            </div>
          </div>
        )}

        {pinMode && !locatingStop && (
          <div className="plan-instruction-pill" role="status">
            <span>Click the map to place a pin</span>
            <div className="plan-instruction-actions">
              <button
                type="button"
                className="btn btn-primary btn-compact"
                onClick={() => {
                  const center = mapControlsRef.current?.getCenter();
                  if (center) dropPin(center);
                }}
              >
                Pin map center
              </button>
              <button
                type="button"
                className="btn-link"
                onClick={() => setPinMode(false)}
              >
                Cancel
              </button>
            </div>
          </div>
        )}
      </div>

      {/* Desktop Left Floating Collapsible Panel */}
      {wide && leftOpen && (
        <aside className="plan-panel plan-panel--left" aria-label="Days and routes">
          <div className="plan-panel-header">
            <div className="map-segments plan-panel-switcher" role="group" aria-label="Days or routes">
              <button
                type="button"
                aria-pressed={leftTab === "days"}
                onClick={() => setLeftTab("days")}
              >
                Days
              </button>
              <button
                type="button"
                aria-pressed={leftTab === "routes"}
                onClick={() => setLeftTab("routes")}
              >
                Routes
              </button>
            </div>
            <button
              type="button"
              className="plan-collapse-btn"
              aria-label="Collapse Days panel"
              title="Collapse Days panel"
              onClick={() => setLeftOpen(false)}
            >
              <ChevronLeftIcon size={18} />
            </button>
          </div>
          {leftTab === "days" ? renderDaysContent() : renderRoutesContent()}
        </aside>
      )}

      {wide && !leftOpen && (
        <button
          type="button"
          className="plan-edge-pill plan-edge-pill--left"
          aria-label="Expand Days panel"
          onClick={() => setLeftOpen(true)}
        >
          <span>Days</span>
          <ChevronRightIcon size={16} />
        </button>
      )}

      {/* Desktop Right Floating Collapsible Panel */}
      {wide && rightOpen && (
        <aside className="plan-panel plan-panel--right" aria-label="Places and explore">
          <div className="plan-panel-header">
            <button
              type="button"
              className="plan-collapse-btn"
              aria-label="Collapse Places panel"
              title="Collapse Places panel"
              onClick={() => setRightOpen(false)}
            >
              <ChevronRightIcon size={18} />
            </button>
            <div className="map-segments plan-panel-switcher" role="group" aria-label="Places or explore">
              <button
                type="button"
                aria-pressed={rightTab === "places"}
                onClick={() => setRightTab("places")}
              >
                Places
              </button>
              <button
                type="button"
                aria-pressed={rightTab === "explore"}
                onClick={() => setRightTab("explore")}
              >
                Explore
              </button>
            </div>
          </div>
          {renderPlacesPanelContent()}
        </aside>
      )}

      {wide && !rightOpen && (
        <button
          type="button"
          className="plan-edge-pill plan-edge-pill--right"
          aria-label="Expand Places panel"
          onClick={() => setRightOpen(true)}
        >
          <ChevronLeftIcon size={16} />
          <span>Places</span>
        </button>
      )}

      {/* Floating Bottom-Center Inspector Card */}
      {inspectorOpen && (
        <div className="plan-inspector-slot">
          <div className="plan-inspector-card" role="region" aria-label="Selected place details">
            {selectedStop && !place ? (
              <>
                <div className="plan-inspector-head">
                  <div className="plan-inspector-copy">
                    <strong className="plan-inspector-title">{selectedStop.title}</strong>
                    {selectedStopSchedule && (selectedStopSchedule.startText || selectedStopSchedule.endText) && (
                      <span className="plan-inspector-sub tabular">
                        {[selectedStopSchedule.startText, selectedStopSchedule.endText]
                          .filter(Boolean)
                          .join(" - ")}
                      </span>
                    )}
                    {(selectedStop.location?.address ||
                      (selectedStop.location?.name &&
                        selectedStop.location.name !== selectedStop.title)) && (
                      <span className="plan-inspector-sub">
                        {selectedStop.location.address ?? selectedStop.location.name}
                      </span>
                    )}
                    <Attribution labels={selectedStop.location?.metadata?.attribution} />
                  </div>
                  <button
                    type="button"
                    className="plan-icon-btn"
                    aria-label="Close details"
                    onClick={onClearSelection}
                  >
                    <CloseIcon size={16} />
                  </button>
                </div>
                <div className="map-action-row">
                  <button
                    type="button"
                    className="btn btn-primary btn-compact"
                    onClick={() => onViewStopInItinerary(selectedStop)}
                  >
                    View in itinerary
                  </button>
                  <button
                    type="button"
                    className="btn btn-secondary btn-compact"
                    onClick={() => onEditStop(selectedStop)}
                  >
                    Edit stop
                  </button>
                  {(capabilities?.manualPins || capabilities?.geocoding) && (
                    <button
                      type="button"
                      className="btn btn-secondary btn-compact"
                      onClick={() => onLocate(selectedStop)}
                    >
                      Change location
                    </button>
                  )}
                </div>
              </>
            ) : place ? (
              <>
                <div className="plan-inspector-head">
                  <div className="plan-inspector-copy">
                    <div className="plan-inspector-title-row">
                      <strong className="plan-inspector-title">{place.name}</strong>
                      {place.metadata?.category && (
                        <span className="plan-mini-pill plan-mini-pill--category">
                          {place.metadata.category}
                        </span>
                      )}
                    </div>
                    {place.address && (
                      <span className="plan-inspector-sub">{place.address}</span>
                    )}
                    <span className="plan-inspector-sub tabular">
                      {place.latitude.toFixed(5)}, {place.longitude.toFixed(5)}
                    </span>
                    {place.metadata?.timeZone && (
                      <span className="plan-inspector-sub">
                        Suggested time zone · {place.metadata.timeZone}
                      </span>
                    )}
                    <Attribution labels={place.metadata?.attribution} />
                    {placeStatus && (
                      <p className="field-hint" role="status">
                        {placeStatus}
                      </p>
                    )}
                  </div>
                  <button
                    type="button"
                    className="plan-icon-btn"
                    aria-label="Close details"
                    onClick={() => {
                      request.cancel();
                      setLookingUpAddress(false);
                      setPlace(undefined);
                    }}
                  >
                    <CloseIcon size={16} />
                  </button>
                </div>
                <div className="map-action-row">
                  {selectedSavedPlace ? (
                    <>
                      <button
                        type="button"
                        className="btn btn-primary btn-compact"
                        onClick={() => {
                          setTargetDay(defaultDay);
                          setAddingSaved(selectedSavedPlace);
                        }}
                      >
                        Add to day
                      </button>
                      <button
                        type="button"
                        className="btn btn-secondary btn-compact"
                        onClick={() =>
                          setEdit({
                            point: [
                              selectedSavedPlace.location.longitude,
                              selectedSavedPlace.location.latitude,
                            ],
                            place: selectedSavedPlace,
                            revision: snapshot.trip.revision,
                          })
                        }
                      >
                        Edit place
                      </button>
                    </>
                  ) : (
                    <>
                      <button
                        type="button"
                        className="btn btn-primary btn-compact"
                        onClick={() => {
                          request.cancel();
                          setPlaceStatus("");
                          setLookingUpAddress(false);
                          setEdit({
                            point: [place.longitude, place.latitude],
                            revision: snapshot.trip.revision,
                          });
                        }}
                      >
                        Save place
                      </button>
                      <button
                        type="button"
                        className="btn btn-secondary btn-compact"
                        onClick={() => {
                          request.cancel();
                          setPlaceStatus("");
                          setLookingUpAddress(false);
                          const target = selectedDay !== "all" ? selectedDay : defaultDay;
                          onAddLocation(place, target);
                          setPlace(undefined);
                        }}
                      >
                        Add to day
                      </button>
                      {capabilities?.reverseGeocoding && !place.address && (
                        <button
                          type="button"
                          className="btn btn-secondary btn-compact"
                          disabled={!online || lookingUpAddress}
                          onClick={lookupPlaceAddress}
                        >
                          Look up address
                        </button>
                      )}
                    </>
                  )}
                  <button
                    type="button"
                    className="btn btn-secondary btn-compact"
                    onClick={() => {
                      request.cancel();
                      setLookingUpAddress(false);
                      setPlace(undefined);
                    }}
                  >
                    Close details
                  </button>
                </div>
              </>
            ) : null}
          </div>
        </div>
      )}

      {/* Mobile Overlay Sheet (< 960px) */}
      {!wide && mobileSheet !== "map" && (
        <div
          className="plan-mobile-sheet"
          role="region"
          aria-label={
            mobileSheet === "days"
              ? "Days panel"
              : mobileSheet === "places"
                ? "Places panel"
                : "Routes panel"
          }
        >
          <div className="plan-mobile-sheet-header">
            {mobileSheet === "places" ? (
              <div className="map-segments" role="group" aria-label="Places or explore">
                <button
                  type="button"
                  aria-pressed={rightTab === "places"}
                  onClick={() => setRightTab("places")}
                >
                  Places
                </button>
                <button
                  type="button"
                  aria-pressed={rightTab === "explore"}
                  onClick={() => setRightTab("explore")}
                >
                  Explore
                </button>
              </div>
            ) : (
              <h2 className="plan-mobile-sheet-title">
                {mobileSheet === "days" ? "Days" : "Routes"}
              </h2>
            )}
            <button
              type="button"
              className="plan-collapse-btn"
              aria-label="Show map"
              onClick={() => setMobileSheet("map")}
            >
              <CloseIcon size={18} />
            </button>
          </div>
          {mobileSheet === "days"
            ? renderDaysContent()
            : mobileSheet === "routes"
              ? renderRoutesContent()
              : renderPlacesPanelContent()}
        </div>
      )}

      {/* Mobile Bottom Pill Switcher (< 960px) */}
      {!wide && (
        <div className="plan-mobile-bar-slot">
          <div className="map-segments plan-mobile-bar" role="group" aria-label="Plan view">
            <button
              type="button"
              aria-pressed={mobileSheet === "map"}
              onClick={() => setMobileSheet("map")}
            >
              Map
            </button>
            <button
              type="button"
              aria-pressed={mobileSheet === "days"}
              onClick={() => setMobileSheet("days")}
            >
              Days
            </button>
            <button
              type="button"
              aria-pressed={mobileSheet === "places"}
              onClick={() => setMobileSheet("places")}
            >
              Places
            </button>
            <button
              type="button"
              aria-pressed={mobileSheet === "routes"}
              onClick={() => setMobileSheet("routes")}
            >
              Routes
            </button>
          </div>
        </div>
      )}

      {/* Modals */}
      {edit && (
        <PlaceEditor
          api={api}
          point={edit.point}
          place={edit.place}
          initial={edit.place ? undefined : place}
          days={days.map((slot) => slot.date)}
          defaultDay={defaultDay}
          savedPlaces={capabilities?.savedPlaces}
          reverseGeocoding={capabilities?.reverseGeocoding}
          busy={busy}
          online={online}
          feedback={modalFeedback}
          onClose={() => {
            setEdit(undefined);
            setEditorMessage("");
          }}
          onAdd={(location, dayDate) => {
            setEdit(undefined);
            onAddLocation(location, dayDate);
          }}
          onSave={async (location, notes) => {
            const success = await write(
              async () =>
                (
                  await api.writeSavedPlace(
                    snapshot.trip.id,
                    { expectedRevision: edit.revision, location, notes },
                    edit.place?.id,
                  )
                ).snapshot,
              edit.place ? "Saved place updated." : "Place saved to this trip.",
            );
            if (success) {
              setEditorMessage("");
              setEdit(undefined);
              setPlace(undefined);
              setRightTab("places");
              if (wide) setRightOpen(true);
            }
            return success;
          }}
        />
      )}

      {addingSaved && (
        <Modal
          title={`Add ${addingSaved.location.name} to a day`}
          onClose={() => {
            if (!busy) setAddingSaved(undefined);
          }}
        >
          <form
            className="form-stack"
            onSubmit={(event) => {
              event.preventDefault();
              if (busy || !online || !targetDay) return;
              void write(
                async () =>
                  (
                    await api.addSavedPlaceToItinerary(snapshot.trip.id, addingSaved.id, {
                      expectedRevision: snapshot.trip.revision,
                      dayDate: targetDay,
                    })
                  ).snapshot,
                "Saved place added to the itinerary.",
              ).then((success) => {
                if (success) {
                  setEditorMessage("");
                  setAddingSaved(undefined);
                  onAddedSavedPlace(targetDay);
                }
              });
            }}
          >
            {modalFeedback}
            <div className="field">
              <label className="field-label" htmlFor={dayFieldId}>
                Itinerary day
              </label>
              {days.length ? (
                <select
                  id={dayFieldId}
                  className="input"
                  value={targetDay}
                  onChange={(event) => setTargetDay(event.target.value)}
                  required
                >
                  {days.map((slot) => (
                    <option value={slot.date} key={slot.date}>
                      {formatLocalDateLong(slot.date)}
                    </option>
                  ))}
                </select>
              ) : (
                <input
                  id={dayFieldId}
                  className="input"
                  type="date"
                  value={targetDay}
                  onChange={(event) => setTargetDay(event.target.value)}
                  required
                />
              )}
            </div>
            <button
              className="btn btn-primary"
              type="submit"
              disabled={busy || !online || !targetDay}
            >
              Add to itinerary
            </button>
          </form>
        </Modal>
      )}

      {deleting && (
        <ConfirmDialog
          title={deleting.place ? "Delete saved place?" : "Delete saved route?"}
          message={`Remove "${deleting.place?.location.name ?? deleting.route?.name}" from this trip's saved collection?`}
          confirmLabel="Delete"
          destructive
          busy={busy || !online}
          onCancel={() => setDeleting(undefined)}
          onConfirm={() =>
            void write(
              () =>
                deleting.place
                  ? api.deleteSavedPlace(snapshot.trip.id, deleting.place.id, deleting.revision)
                  : api.deleteSavedRoute(snapshot.trip.id, deleting.route!.id, deleting.revision),
              deleting.place ? "Saved place deleted." : "Saved route deleted.",
            ).then(() => setDeleting(undefined))
          }
        />
      )}
    </section>
  );
}
