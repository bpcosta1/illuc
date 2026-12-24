import { useState } from "react";
import type { IllucApiClient } from "../../api/client";
import type { MapPlaceCategory, MapsConfig, PinnedLocation } from "../../api/types";
import { EXPLORE_CATEGORIES, mapError, useMapRequest, viewportQueries, type Coordinates, type MapBounds } from "../../lib/maps";
import { Attribution } from "./Attribution";

export function ExplorePlaces({
  api, capabilities, bounds, bias, online, onSelect, category: controlledCategory, onCategoryChange,
}: {
  api: IllucApiClient;
  capabilities?: MapsConfig["capabilities"];
  bounds: MapBounds | null;
  bias?: Coordinates | null;
  online: boolean;
  onSelect: (location: PinnedLocation) => void;
  category?: MapPlaceCategory;
  onCategoryChange?: (category: MapPlaceCategory) => void;
}) {
  const request = useMapRequest();
  const [internalCategory, setInternalCategory] = useState<MapPlaceCategory>("sights");
  const category = controlledCategory ?? internalCategory;
  const setCategory = (next: MapPlaceCategory) => {
    setInternalCategory(next);
    onCategoryChange?.(next);
  };
  const [query, setQuery] = useState("");
  const [results, setResults] = useState<PinnedLocation[]>([]);
  const [status, setStatus] = useState("");
  const [busy, setBusy] = useState(false);

  function searchArea() {
    const areas = bounds ? viewportQueries(bounds) : [];
    if (!areas.length && (bounds || !bias)) {
      setStatus("Zoom in to the area you want to explore.");
      return;
    }
    const scopes = areas.length ? areas : [{ longitude: bias![0], latitude: bias![1], radiusMeters: 2500 }];
    setBusy(true);
    setResults([]);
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
        setResults([...unique.values()]);
        setStatus(unique.size ? "" : "No places found in this area.");
        setBusy(false);
      },
      (error) => { setBusy(false); setStatus(mapError(error)); },
    );
  }

  return (
    <section className="map-panel" aria-label="Explore places">
      <div className="map-panel-heading"><h3>Explore nearby</h3></div>
      {!capabilities?.places ? <p className="field-hint">Nearby search is unavailable on this server.</p> : (
        <>
          <div className="map-segments map-categories" role="group" aria-label="Place category">
            {(Object.keys(EXPLORE_CATEGORIES) as MapPlaceCategory[]).map((value) => (
              <button type="button" key={value} aria-pressed={category === value} onClick={() => {
                request.cancel();
                setCategory(value);
                setStatus("");
                setResults([]);
                setBusy(false);
              }}>{EXPLORE_CATEGORIES[value]}</button>
            ))}
          </div>
          <div className="explore-search">
            <input type="search" className="input" placeholder="Place name or type" aria-label="Search places by name" value={query} maxLength={160} onChange={(event) => setQuery(event.target.value)} />
            <button type="button" className="btn btn-primary btn-compact" disabled={busy || !online || (!bounds && !bias)} onClick={searchArea}>
              {bounds ? "Search this area" : "Search near trip"}
            </button>
          </div>
          {status && <p className="field-hint" role="status">{status}</p>}
          {!bounds && !bias && <p className="field-hint">Open the map or add a located stop to search nearby.</p>}
          {!!results.length && (
            <ul className="place-results" aria-label="Nearby places">
              {results.map((location) => (
                <li key={location.metadata?.sourceId ?? `${location.name}:${location.longitude}:${location.latitude}`}>
                  <button type="button" className="place-result" onClick={() => onSelect(location)}>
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
