import { useState } from "react";
import type { IllucApiClient } from "../../api/client";
import type { MapPlaceCategory, MapsConfig, PinnedLocation } from "../../api/types";
import { EXPLORE_CATEGORIES, mapError, useMapRequest, viewportQueries, type Coordinates, type MapBounds } from "../../lib/maps";
import { Attribution } from "./Attribution";
import { btnClass, fieldHintClass, inputClass } from "../uiClasses";

const placeResultClass =
  "place-result grid grid-cols-[20px_minmax(0,1fr)_16px] gap-3 items-center p-3.5 rounded-xl [&_strong]:block " +
  "[&_strong]:text-[.96rem] [&_strong]:text-text-primary [&_strong]:mb-[3px] [&[aria-selected=true]]:bg-selected " +
  "[&_i]:w-4 [&_i]:h-4 [&_i]:border [&_i]:border-solid [&_i]:border-current [&_i]:rounded-[50%] " +
  "[&[aria-selected=true]_i]:border-5 [&[aria-selected=true]_i]:border-solid [&[aria-selected=true]_i]:border-current";

export function ExplorePlaces({
  api, capabilities, bounds, getBounds, getCenter, bias, online, onSelect, results, onResults,
}: {
  api: IllucApiClient;
  capabilities?: MapsConfig["capabilities"];
  bounds: MapBounds | null;
  getBounds: () => MapBounds | null;
  getCenter: () => Coordinates | null;
  bias?: Coordinates | null;
  online: boolean;
  onSelect: (location: PinnedLocation) => void;
  results: PinnedLocation[];
  onResults: (results: PinnedLocation[]) => void;
}) {
  const request = useMapRequest();
  const [category, setCategory] = useState<MapPlaceCategory>("sights");
  const [query, setQuery] = useState("");
  const [status, setStatus] = useState("");
  const [busy, setBusy] = useState(false);

  function searchArea(aroundCenter = false) {
    const currentBounds = getBounds();
    const areas = !aroundCenter && currentBounds ? viewportQueries(currentBounds) : [];
    const center = getCenter() ?? bias;
    if (!areas.length && ((!aroundCenter && currentBounds) || !center)) {
      setStatus("Zoom in to the area you want to explore.");
      return;
    }
    const scopes = areas.length ? areas : [{ longitude: center![0], latitude: center![1], radiusMeters: 2500 }];
    setBusy(true);
    onResults([]);
    setStatus("Looking for places…");
    void request.run(
      (signal) => Promise.all(scopes.map((scope) => api.searchMapPlaces({
        ...scope, category, q: query.trim().length >= 2 ? query.trim() : undefined, limit: 8,
      }, signal))),
      (responses) => {
        const unique = new Map<string, PinnedLocation>();
        for (const { results } of responses) {
          for (const location of results) {
            unique.set(location.metadata?.sourceId ?? `${location.name}:${location.longitude}:${location.latitude}`, location);
          }
        }
        onResults([...unique.values()]);
        setStatus(unique.size ? "" : "No places found in this area.");
        setBusy(false);
      },
      (error) => { setBusy(false); setStatus(mapError(error)); },
    );
  }

  return (
    <section className="map-panel" aria-label="Explore places">
      <div className="map-panel-heading"><h3>Explore nearby</h3></div>
      {!capabilities?.places ? <p className={fieldHintClass}>Nearby search is unavailable on this server.</p> : (
        <>
          <div className="map-segments map-categories" role="group" aria-label="Place category">
            {(Object.keys(EXPLORE_CATEGORIES) as MapPlaceCategory[]).map((value) => (
              <button type="button" key={value} aria-pressed={category === value} onClick={() => {
                request.cancel();
                setCategory(value);
                setStatus("");
                onResults([]);
                setBusy(false);
              }}>{EXPLORE_CATEGORIES[value]}</button>
            ))}
          </div>
          <form className="explore-search" onSubmit={(event) => { event.preventDefault(); searchArea(true); }}>
            <input type="search" className={inputClass()} placeholder="Place name or type" aria-label="Search places by name" value={query} maxLength={160} onChange={(event) => setQuery(event.target.value)} />
            <button type="submit" className={btnClass("secondary", { compact: true })} disabled={busy || !online || (!bounds && !bias)}>Search nearby</button>
            <button type="button" className={btnClass("primary", { compact: true })} disabled={busy || !online || (!bounds && !bias)} onClick={() => searchArea()}>
              {bounds ? "Search this area" : "Search near trip"}
            </button>
          </form>
          {status && <p className={fieldHintClass} role="status">{status}</p>}
          {!bounds && !bias && <p className={fieldHintClass}>Open the map or add a located stop to search nearby.</p>}
          {!!results.length && (
            <ul className="place-results" aria-label="Nearby places">
              {results.map((location) => (
                <li key={location.metadata?.sourceId ?? `${location.name}:${location.longitude}:${location.latitude}`}>
                  <button type="button" className={placeResultClass} onClick={() => onSelect(location)}>
                    <strong>{location.name}</strong>
                    {location.address && <span>{location.address}</span>}
                  </button>
                  <Attribution labels={location.metadata?.attribution} />
                </li>
              ))}
            </ul>
          )}
        </>
      )}
    </section>
  );
}
