import { useState } from "react";
import type { IllucApiClient } from "../../api/client";
import type { MapPlaceCategory, MapsConfig, PinnedLocation } from "../../api/types";
import { EXPLORE_CATEGORIES, mapError, useMapRequest, viewportQueries, type Coordinates, type MapBounds } from "../../lib/maps";
import { Attribution } from "./Attribution";
import { btnClass, fieldHintClass, inputClass } from "../uiClasses";
import { mapSegmentsClass, placeResultBaseClass, placeResultsClass } from "./mapUiClasses";

const placeResultClass =
  `${placeResultBaseClass} flex flex-col justify-center items-start`;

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
    <section className="map-panel grid gap-2" aria-label="Explore places">
      <div className="map-panel-heading flex items-baseline justify-between gap-2 text-text-secondary text-[0.8125rem] [&_h3]:text-[0.9375rem] [&_h3]:m-0 [&_h3]:text-text-primary"><h3>Explore nearby</h3></div>
      {!capabilities?.places ? <p className={fieldHintClass}>Nearby search is unavailable on this server.</p> : (
        <>
          <div className={`${mapSegmentsClass} map-categories flex-wrap`} role="group" aria-label="Place category">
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
          <form className="explore-search grid grid-cols-[minmax(0,1fr)] gap-2 [&_.input]:w-full [&_.input]:min-w-0 [&_.btn]:justify-self-start [&_.btn]:min-h-11" onSubmit={(event) => { event.preventDefault(); searchArea(true); }}>
            <input type="search" className={inputClass()} placeholder="Place name or type" aria-label="Search places by name" value={query} maxLength={160} onChange={(event) => setQuery(event.target.value)} />
            <button type="submit" className={btnClass("secondary", { compact: true })} disabled={busy || !online || (!bounds && !bias)}>Search nearby</button>
            <button type="button" className={btnClass("primary", { compact: true })} disabled={busy || !online || (!bounds && !bias)} onClick={() => searchArea()}>
              {bounds ? "Search this area" : "Search near trip"}
            </button>
          </form>
          {status && <p className={fieldHintClass} role="status">{status}</p>}
          {!bounds && !bias && <p className={fieldHintClass}>Open the map or add a located stop to search nearby.</p>}
          {!!results.length && (
            <ul className={placeResultsClass} aria-label="Nearby places">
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
