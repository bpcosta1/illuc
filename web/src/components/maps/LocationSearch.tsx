import { useEffect, useId, useState } from "react";
import type { IllucApiClient } from "../../api/client";
import type { MapsConfig, PinnedLocation } from "../../api/types";
import { mapError, type Coordinates } from "../../lib/maps";
import { Attribution } from "./Attribution";

interface SearchState {
  results: PinnedLocation[];
  status: string;
}

export function LocationSearch({
  api, capabilities, bias, label = "Search places", onSelect,
}: {
  api: IllucApiClient;
  capabilities?: MapsConfig["capabilities"];
  bias?: Coordinates | null;
  label?: string;
  onSelect: (location: PinnedLocation) => void;
}) {
  const id = useId();
  const [query, setQuery] = useState("");
  const [committed, setCommitted] = useState<{ query: string }>();
  const [state, setState] = useState<SearchState>();
  const [longitude, latitude] = bias ?? [];
  const autocomplete = capabilities?.autocomplete;
  const geocoding = capabilities?.geocoding;
  const committedQuery = committed?.query;
  const text = query.trim();

  useEffect(() => {
    if (text.length < 2 || (!committed && !autocomplete)) return;
    if (committed && committedQuery !== text) return;
    const controller = new AbortController();
    const timeout = window.setTimeout(() => {
      void api.searchMapLocations(
        committed && geocoding ? "geocode" : "autocomplete",
        { q: text, latitude, longitude, limit: 6 },
        controller.signal,
      ).then(({ results }) => {
        if (!controller.signal.aborted) {
          setState({ results, status: results.length === 0 ? "No places found." : "" });
        }
      }).catch((error: unknown) => {
        if (!controller.signal.aborted) setState({ results: [], status: mapError(error) });
      });
    }, committed ? 0 : 300);
    return () => { window.clearTimeout(timeout); controller.abort(); };
  }, [api, text, committed, committedQuery, latitude, longitude, autocomplete, geocoding]);

  if (!autocomplete && !geocoding) return null;

  function search() {
    if (text.length < 2) return;
    setState(undefined);
    setCommitted({ query: text });
  }

  return (
    <div className="place-search">
      <label className="field-label" htmlFor={id}>{label}</label>
      <div className="place-search-input">
        <input
          id={id} type="search" className="input" autoComplete="off" maxLength={160}
          placeholder="Address, city, or landmark" value={query} aria-controls={`${id}-results`}
          onChange={(event) => {
            setState(undefined);
            setCommitted(undefined);
            setQuery(event.target.value);
          }}
          onKeyDown={(event) => {
            if (event.key === "Enter") { event.preventDefault(); search(); }
            if (event.key === "Escape" && (query || state)) {
              event.preventDefault();
              setQuery("");
              setState(undefined);
              setCommitted(undefined);
            }
          }}
        />
        <button type="button" className="btn btn-secondary btn-compact" disabled={text.length < 2} onClick={search}>
          Search
        </button>
      </div>
      <div id={`${id}-results`}>
        <p className="field-hint" role="status">
          {state?.status ?? (!state && text.length >= 2 && (committed || autocomplete) ? "Searching…" : "")}
        </p>
        {!!state?.results.length && (
          <ul className="place-results" aria-label="Place results">
            {state.results.map((location, index) => (
              <li key={location.metadata?.sourceId ?? `${location.longitude}:${location.latitude}:${index}`}>
                <button type="button" className="place-result" onClick={() => {
                  onSelect(location);
                  setQuery("");
                  setState(undefined);
                  setCommitted(undefined);
                }}>
                  <strong>{location.name}</strong>
                  {location.address && <span>{location.address}</span>}
                </button>
                <Attribution labels={location.metadata?.attribution} />
              </li>
            ))}
          </ul>
        )}
      </div>
    </div>
  );
}
