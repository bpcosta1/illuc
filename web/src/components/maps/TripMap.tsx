import { useId, useMemo, useState } from "react";
import type { IllucApiClient } from "../../api/client";
import type { CalculatedRoute, ItineraryStop, MapsConfig, PinnedLocation, RouteMode, SavedPlace, SavedRoute, TripSnapshot } from "../../api/types";
import { formatLocalDateLong, type TripDaySlot } from "../../lib/dates";
import { coordinates, dayColors, mapError, routeKey, routeMatches, routeModes, travelSummary, useMapRequest, type Coordinates, type MapBounds } from "../../lib/maps";
import { ConfirmDialog } from "../ConfirmDialog";
import { MapPinIcon } from "../Icons";
import { Modal } from "../Modal";
import { Attribution } from "./Attribution";
import { DayRoutes, type RouteState, type TripWrite } from "./DayRoutes";
import { ExplorePlaces } from "./ExplorePlaces";
import { LocationSearch } from "./LocationSearch";
import { MapCanvas, type MapLines, type MapPin } from "./MapCanvas";
import { PlaceEditor } from "./PlaceEditor";

interface TripMapProps {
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
  feedback?: string;
  reload?: () => Promise<TripSnapshot | null>;
  visible: boolean;
  write: TripWrite;
  onConflict: () => void;
  onMapSelect: (stop: ItineraryStop, point: Coordinates) => void;
  onViewStop: (stop: ItineraryStop) => void;
  onLocate: (stop?: ItineraryStop) => void;
  onEditLocation: (stop: ItineraryStop, location?: PinnedLocation) => void;
  onAddLocation: (location: PinnedLocation, dayDate: string) => void;
  onAddedSavedPlace: (day: string) => void;
}

type Tab = "plan" | "explore" | "saved";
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
  return { type: "Feature", geometry: { type: "LineString", coordinates: wrapped }, properties: { color, dashed } };
}

export function TripMap({
  api, config, configError, retryConfig, snapshot, days, selectedDay, defaultDay, selection, locatingStop,
  online, busy, feedback, reload, visible, write, onConflict, onMapSelect, onViewStop, onLocate, onEditLocation, onAddLocation, onAddedSavedPlace,
}: TripMapProps) {
  const request = useMapRequest();
  const dayFieldId = useId();
  const [tab, setTab] = useState<Tab>("plan");
  const [mode, setMode] = useState<RouteMode>("walking");
  const [calculated, setCalculated] = useState<RouteState>();
  const [bounds, setBounds] = useState<MapBounds | null>(null);
  const [pinMode, setPinMode] = useState(false);
  const [selectedPlace, setSelectedPlace] = useState<{ location: PinnedLocation; selection: TripMapProps["selection"] }>();
  const place = selectedPlace?.selection === selection ? selectedPlace?.location : undefined;
  const placeFocus = useMemo(() => place ? { point: [place.longitude, place.latitude] as Coordinates } : undefined, [place]);

  function setPlace(location?: PinnedLocation) {
    setSelectedPlace(location ? { location, selection } : undefined);
  }
  const [placeStatus, setPlaceStatus] = useState("");
  const [edit, setEdit] = useState<EditPlace>();
  const [addingSaved, setAddingSaved] = useState<SavedPlace>();
  const [targetDay, setTargetDay] = useState(defaultDay);
  const [deleting, setDeleting] = useState<{ place?: SavedPlace; route?: SavedRoute; revision: number }>();
  const [savedRouteView, setSavedRouteView] = useState<{ routeId: string; selection: TripMapProps["selection"] }>();
  const openedRoute = savedRouteView?.selection === selection ? savedRouteView?.routeId : undefined;
  const [retryMap, setRetryMap] = useState(0);
  const [basemap, setBasemap] = useState(() => {
    try { return localStorage.getItem("illuc.basemap") !== "hidden"; } catch { return true; }
  });
  const [reloadPending, setReloadPending] = useState(false);
  const [editorMessage, setEditorMessage] = useState("");

  const capabilities = config?.capabilities;
  const style = config?.style;
  const usableStyle = style?.mode !== "disabled" && style?.url;
  const visibleBounds = visible && basemap && usableStyle ? bounds : null;
  const savedPlaces = snapshot.savedPlaces ?? noPlaces;
  const savedRoutes = snapshot.savedRoutes ?? noRoutes;
  const day = days.find((item) => item.date === selectedDay) ?? (days.length === 1 ? days[0] : undefined);
  const shownDays = useMemo(() => visibleStops(days, selectedDay), [days, selectedDay]);
  const savedRoute = savedRoutes.find((item) => day && routeMatches(item, mode, day.stops));
  const liveRoute = calculated?.key === routeKey(day, mode) ? calculated?.route : undefined;
  const route = liveRoute ?? savedRoute?.route;
  const archive = tab === "saved" ? savedRoutes.find((item) => item.id === openedRoute) : undefined;
  const destination = coordinates(snapshot.trip.destination);
  const bias = day?.stops.map((stop) => coordinates(stop.location)).find(Boolean)
    ?? days.flatMap((item) => item.stops).map((stop) => coordinates(stop.location)).find(Boolean)
    ?? destination
    ?? coordinates(savedPlaces[0]?.location);
  const selectedStop = days.flatMap((item) => item.stops).find((stop) => stop.id === selection?.stopId && (selectedDay === "all" || stop.dayDate === selectedDay));

  const pins = useMemo(() => {
    if (archive) return archive.waypoints.map((point, index) => ({
      id: `archive:${index}`, title: `Waypoint ${index + 1}`, label: String(index + 1),
      position: [point.longitude, point.latitude] as Coordinates, color: dayColors[0]!,
    }));
    const pins: MapPin[] = [];
    for (const [dayIndex, slot] of days.entries()) {
      if (selectedDay !== "all" && slot.date !== selectedDay) continue;
      for (const [index, stop] of slot.stops.entries()) {
        const primary = coordinates(stop.location);
        const arrival = coordinates(stop.arrivalLocation);
        const color = dayColors[dayIndex % dayColors.length]!;
        if (primary) pins.push({ id: stop.id, title: stop.title, position: primary, label: String(index + 1), color });
        if (arrival) pins.push({
          id: `${stop.id}:arrival`, title: `${stop.title} arrival`, position: arrival,
          label: `${index + 1}${primary ? "b" : ""}`, color,
        });
      }
    }
    if (tab === "saved") {
      for (const saved of savedPlaces) pins.push({
        id: `saved:${saved.id}`, title: saved.location.name, position: [saved.location.longitude, saved.location.latitude],
        label: "★", color: "#805716",
      });
    }
    if (place) pins.push({ id: "place", title: place.name, position: [place.longitude, place.latitude], label: "•", color: "#805716" });
    if (edit?.point && !edit.place) pins.push({ id: "draft", title: "New pin", position: edit.point, label: "+", color: "#805716" });
    return pins;
  }, [archive, days, selectedDay, tab, savedPlaces, place, edit]);

  const lines = useMemo<MapLines>(() => {
    const features: MapLines["features"] = [];
    function addRoute(value: CalculatedRoute, color: string) {
      for (const points of value.geometry.coordinates) {
        if (points.length >= 2) features.push(line(points, color, false));
      }
    }

    if (archive) addRoute(archive.route, dayColors[0]!);
    else {
      for (const slot of shownDays) {
        const color = dayColors[days.indexOf(slot) % dayColors.length]!;
        const routed = (slot === day ? route : undefined) ?? savedRoutes.find((item) => routeMatches(item, mode, slot.stops))?.route;
        if (routed) addRoute(routed, color);
        else {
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

  function choosePlace(location: PinnedLocation) {
    setPlace(location);
    setPlaceStatus("");
    setSavedRouteView(undefined);
    request.cancel();
    if (locatingStop) {
      onEditLocation(locatingStop, location);
      setPlace(undefined);
      return;
    }
    const sourceId = location.metadata?.sourceId;
    if (!capabilities?.placeDetails || !sourceId || !online) return;
    setPlaceStatus("Loading place details…");
    void request.run(
      (signal) => api.getMapPlaceDetail(sourceId, signal),
      (result) => { setPlace(result); setPlaceStatus(""); },
      (error) => setPlaceStatus(mapError(error)),
    );
  }

  function dropPin(point: Coordinates) {
    if (locatingStop) {
      onEditLocation(locatingStop, {
        name: locatingStop.location?.name ?? locatingStop.title,
        address: locatingStop.location?.metadata ? undefined : locatingStop.location?.address ?? undefined,
        latitude: point[1], longitude: point[0],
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
        setPlace(saved.location);
        setPlaceStatus("");
        request.cancel();
      }
      return;
    }
    const stop = shownDays.flatMap((item) => item.stops).find((item) => item.id === id || `${item.id}:arrival` === id);
    const pin = pins.find((item) => item.id === id);
    if (!stop || !pin) return;
    request.cancel();
    setPlace(undefined);
    onMapSelect(stop, pin.position);
  }

  function changeTab(next: Tab) {
    request.cancel();
    setPinMode(false);
    setTab(next);
    setPlace(undefined);
    setSavedRouteView(undefined);
  }

  function reloadEditor() {
    if (!reload || reloadPending) return;
    setReloadPending(true);
    void reload().then((latest) => {
      if (!latest) return;
      if (edit?.place && !latest.savedPlaces?.some((item) => item.id === edit.place?.id)) {
        setEditorMessage("This saved place was deleted. Close the editor to return to the collection.");
        return;
      }
      if (edit) setEdit({ ...edit, revision: latest.trip.revision });
      setEditorMessage("Latest trip loaded. Review your draft before saving.");
    }).finally(() => setReloadPending(false));
  }

  const modalFeedback = (
    <>
      {feedback && <p className="field-error" role="alert">{feedback}</p>}
      {reload && <button className="btn btn-secondary btn-compact" type="button" disabled={reloadPending} onClick={reloadEditor}>Reload latest and keep draft</button>}
      {editorMessage && <p className="field-hint" role="status">{editorMessage}</p>}
    </>
  );

  return (
    <aside className="trip-map" aria-label="Trip map planner">
      <div className="trip-map-top">
        <div className="trip-map-title"><MapPinIcon size={20} /><h2 tabIndex={-1}>Trip map</h2></div>
        <div className="map-segments" role="group" aria-label="Map tools">
          <button type="button" aria-pressed={tab === "plan"} onClick={() => changeTab("plan")}>Plan</button>
          {capabilities?.places && <button type="button" aria-pressed={tab === "explore"} onClick={() => changeTab("explore")}>Explore</button>}
          {(capabilities?.savedPlaces || capabilities?.savedRoutes || !!savedPlaces.length || !!savedRoutes.length) &&
            <button type="button" aria-pressed={tab === "saved"} onClick={() => changeTab("saved")}>Saved</button>}
        </div>
      </div>
      {usableStyle && basemap && visible ? (
        <MapCanvas key={`${style.url}:${retryMap}`} styleUrl={style.url!} pins={pins} lines={lines} initialCenter={destination}
          fitKey={`${selectedDay}:${archive?.id ?? ""}:${tab === "saved"}:${pins.length > 0}:${route ? mode : ""}`}
          selected={place ? "place" : selection ? pins.find((pin) =>
            (pin.id === selection.stopId || pin.id === `${selection.stopId}:arrival`) && pin.position[0] === selection.point[0] && pin.position[1] === selection.point[1],
          )?.id : undefined}
          focus={archive ? undefined : placeFocus ?? selection} pinMode={pinMode || Boolean(locatingStop)}
          onTogglePin={!archive && capabilities?.manualPins && !locatingStop ? () => setPinMode(!pinMode) : undefined}
          onPin={dropPin} onSelect={selectPin} onViewport={setBounds} onRetry={() => setRetryMap((value) => value + 1)} />
      ) : (
        <div className="map-fallback map-fallback--static" role="status">
          <MapPinIcon size={25} />
          <span>{configError ? "Map settings could not be loaded." : !config ? "Loading map settings…" : !usableStyle ? "Basemap disabled on this server." : "Basemap hidden."}</span>
        </div>
      )}
      <div className="map-caption">
        {hasConnectors && usableStyle && basemap && <span className="route-legend"><span /> Direct connections</span>}
        {usableStyle && basemap && style.mode === "custom" && <Attribution labels={style.attribution} />}
      </div>
      <div className="map-workbench">
        {locatingStop && (
          <div className="map-pin-instructions" role="status">
            <strong>Set the location for {locatingStop.title}</strong>
            <span>Choose a point on the map or search for a place.</span>
            <div className="map-action-row">
              <button className="btn-link" type="button" onClick={() => onEditLocation(locatingStop)}>Edit coordinates manually</button>
              <button className="btn-link" type="button" onClick={() => onLocate()}>Cancel location edit</button>
            </div>
          </div>
        )}
        {pinMode && <p className="map-pin-instructions" role="status">Click or tap the map to place a pin.</p>}
        <div className="map-action-row">
          {!archive && (capabilities?.manualPins || capabilities?.savedPlaces) && !locatingStop && (
            <button className="btn btn-secondary btn-compact" type="button" onClick={() => { setPlace(undefined); setEdit({ point: bias ?? null, revision: snapshot.trip.revision }); }}>Enter coordinates</button>
          )}
          {!!configError && <button className="btn btn-secondary btn-compact" type="button" onClick={retryConfig}>Retry map settings</button>}
        </div>
        {online && <LocationSearch api={api} capabilities={capabilities} bias={bias} onSelect={choosePlace} label="Find a destination or place" />}
        {selectedStop && !place && !archive && (
          <div className="map-place-detail">
            <strong>{selectedStop.title}</strong>
            <span>{selectedStop.location?.address ?? selectedStop.location?.name}</span>
            <Attribution labels={selectedStop.location?.metadata?.attribution} />
            <div className="map-action-row">
              <button type="button" className="btn btn-secondary btn-compact" onClick={() => onViewStop(selectedStop)}>View itinerary stop</button>
              {(capabilities?.manualPins || capabilities?.geocoding) &&
                <button type="button" className="btn btn-secondary btn-compact" onClick={() => onLocate(selectedStop)}>Change location</button>}
            </div>
          </div>
        )}
        {place && (
          <div className="map-place-detail">
            <strong>{place.name}</strong>
            <span>{[place.metadata?.category, place.address].filter(Boolean).join(" · ")}</span>
            {place.metadata?.timeZone && <span>Suggested time zone · {place.metadata.timeZone}</span>}
            <Attribution labels={place.metadata?.attribution} />
            {placeStatus && <p className="field-hint" role="status">{placeStatus}</p>}
            <div className="map-action-row">
              <button type="button" className="btn btn-primary btn-compact" onClick={() => {
                request.cancel();
                setPlaceStatus("");
                setEdit({ point: [place.longitude, place.latitude], revision: snapshot.trip.revision });
              }}>Use this place</button>
              <button type="button" className="btn btn-secondary btn-compact" onClick={() => {
                request.cancel();
                setPlace(undefined);
              }}>Close details</button>
            </div>
          </div>
        )}
        <div hidden={tab !== "plan"}>
          <DayRoutes key={day?.date ?? "all"} api={api} capabilities={capabilities} snapshot={snapshot}
            day={day} mode={mode} onMode={setMode} calculated={calculated} onCalculated={setCalculated}
            route={route} saved={savedRoute} feedback={modalFeedback} busy={busy} online={online} write={write} onConflict={onConflict} />
        </div>
        {tab === "explore" && (
          <ExplorePlaces api={api} capabilities={capabilities} bounds={visibleBounds} bias={bias} online={online} onSelect={choosePlace} />
        )}
        {tab === "saved" && (
          <section aria-label="Saved collection" className="map-panel">
            <div className="map-panel-heading"><h3>Saved places</h3></div>
            {!savedPlaces.length && <p className="field-hint">Save places from a pin or search result to collect ideas for this trip.</p>}
            <ul className="saved-map-list">
              {savedPlaces.map((saved) => (
                <li key={saved.id}>
                  <button type="button" className="place-result" onClick={() => selectPin(`saved:${saved.id}`)}>
                    <strong>{saved.location.name}</strong>
                    {saved.location.address && <span>{saved.location.address}</span>}
                  </button>
                  {saved.notes && <p className="field-hint">{saved.notes}</p>}
                  <Attribution labels={saved.location.metadata?.attribution} />
                  <div className="map-action-row">
                    <button className="btn btn-secondary btn-compact" type="button" onClick={() => {
                      setTargetDay(defaultDay);
                      setAddingSaved(saved);
                    }}>Add to day</button>
                    <button className="btn btn-secondary btn-compact" type="button" onClick={() => setEdit({
                      point: [saved.location.longitude, saved.location.latitude], place: saved, revision: snapshot.trip.revision,
                    })}>Edit place</button>
                    <button className="btn btn-ghost-danger btn-compact" type="button" onClick={() => setDeleting({ place: saved, revision: snapshot.trip.revision })}>Delete place</button>
                  </div>
                </li>
              ))}
            </ul>
            <div className="map-panel-heading"><h3>Saved routes</h3></div>
            {!savedRoutes.length && <p className="field-hint">Saved day routes will appear here.</p>}
            <ul className="saved-map-list">
              {savedRoutes.map((saved) => (
                <li key={saved.id}>
                  <strong>{saved.name}</strong>
                  <p className="field-hint">{routeModes[saved.mode]} · {travelSummary(saved.route)}</p>
                  <Attribution labels={saved.route.attribution} />
                  <div className="map-action-row">
                    <button className="btn btn-secondary btn-compact" type="button" aria-pressed={openedRoute === saved.id} onClick={() => {
                      setSavedRouteView(openedRoute === saved.id ? undefined : { routeId: saved.id, selection });
                      setPlace(undefined);
                    }}>{openedRoute === saved.id ? "Close saved route" : "View saved route"}</button>
                    <button className="btn btn-ghost-danger btn-compact" type="button" onClick={() => setDeleting({ route: saved, revision: snapshot.trip.revision })}>Delete route</button>
                  </div>
                  {openedRoute === saved.id && <p className="field-hint">Showing the route as saved.</p>}
                </li>
              ))}
            </ul>
          </section>
        )}
        <details className="map-privacy">
          <summary>Map privacy and settings</summary>
          <p>Basemap requests share your IP address and visible map area with the tile host. Searches share your query or area with the configured provider. Routing shares stop coordinates.</p>
          {usableStyle && (
            <button type="button" className="btn btn-secondary btn-compact" onClick={() => {
              try { localStorage.setItem("illuc.basemap", basemap ? "hidden" : "shown"); } catch { /* Storage may be disabled. */ }
              setBounds(null);
              setBasemap(!basemap);
              setPinMode(false);
            }}>{basemap ? "Hide basemap" : "Show basemap"}</button>
          )}
        </details>
      </div>
      {edit && (
        <PlaceEditor api={api} point={edit.point} place={edit.place} initial={edit.place ? undefined : place}
          days={days.map((slot) => slot.date)} defaultDay={defaultDay} savedPlaces={capabilities?.savedPlaces}
          reverseGeocoding={capabilities?.reverseGeocoding} busy={busy} online={online} feedback={modalFeedback}
          onClose={() => { setEdit(undefined); setEditorMessage(""); }}
          onAdd={(location, dayDate) => { setEdit(undefined); onAddLocation(location, dayDate); }}
          onSave={async (location, notes) => {
            const success = await write(
              async () => (await api.writeSavedPlace(snapshot.trip.id, {
                expectedRevision: edit.revision, location, notes,
              }, edit.place?.id)).snapshot,
              edit.place ? "Saved place updated." : "Place saved to this trip.",
            );
            if (success) {
              setEditorMessage("");
              setEdit(undefined);
              setPlace(undefined);
              setTab("saved");
            }
            return success;
          }} />
      )}
      {addingSaved && (
        <Modal title={`Add ${addingSaved.location.name} to a day`} onClose={() => { if (!busy) setAddingSaved(undefined); }}>
          <form className="form-stack" onSubmit={(event) => {
            event.preventDefault();
            if (busy || !online || !targetDay) return;
            void write(
              async () => (await api.addSavedPlaceToItinerary(snapshot.trip.id, addingSaved.id, {
                expectedRevision: snapshot.trip.revision, dayDate: targetDay,
              })).snapshot,
              "Saved place added to the itinerary.",
            ).then((success) => {
              if (success) { setEditorMessage(""); setAddingSaved(undefined); onAddedSavedPlace(targetDay); }
            });
          }}>
            {modalFeedback}
            <div className="field">
              <label className="field-label" htmlFor={dayFieldId}>Itinerary day</label>
              {days.length ? (
                <select id={dayFieldId} className="input" value={targetDay} onChange={(event) => setTargetDay(event.target.value)} required>
                  {days.map((slot) => <option value={slot.date} key={slot.date}>{formatLocalDateLong(slot.date)}</option>)}
                </select>
              ) : <input id={dayFieldId} className="input" type="date" value={targetDay} onChange={(event) => setTargetDay(event.target.value)} required />}
            </div>
            <button className="btn btn-primary" type="submit" disabled={busy || !online || !targetDay}>Add to itinerary</button>
          </form>
        </Modal>
      )}
      {deleting && (
        <ConfirmDialog title={deleting.place ? "Delete saved place?" : "Delete saved route?"}
          message={`Remove “${deleting.place?.location.name ?? deleting.route?.name}” from this trip's saved collection?`}
          confirmLabel="Delete" destructive busy={busy || !online} onCancel={() => setDeleting(undefined)}
          onConfirm={() => void write(
            () => deleting.place
              ? api.deleteSavedPlace(snapshot.trip.id, deleting.place.id, deleting.revision)
              : api.deleteSavedRoute(snapshot.trip.id, deleting.route!.id, deleting.revision),
            deleting.place ? "Saved place deleted." : "Saved route deleted.",
          ).then(() => setDeleting(undefined))}
        />
      )}
    </aside>
  );
}
