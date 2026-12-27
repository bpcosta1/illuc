import { useEffect, useId, useRef, useState } from "react";
import type { IllucApiClient } from "../../api/client";
import type { MapsConfig, PinnedLocation, SavedPlace } from "../../api/types";
import { mapError, type Coordinates } from "../../lib/maps";
import { BookmarkIcon, MapPinIcon, SearchIcon, CloseIcon } from "../Icons";
import { Attribution } from "./Attribution";

interface SearchState {
  results: PinnedLocation[];
  status: string;
}

export function LocationSearch({
  api,
  capabilities,
  bias,
  label = "Search places",
  placeholder,
  hideLabel = false,
  focusToken,
  onSelect,
  shortcut = false,
  savedPlaces = [],
  onSelectSaved,
  allowCustomInput = false,
  value,
  onValueChange,
}: {
  api: IllucApiClient;
  capabilities?: MapsConfig["capabilities"];
  bias?: Coordinates | null;
  label?: string;
  placeholder?: string;
  hideLabel?: boolean;
  focusToken?: number;
  shortcut?: boolean;
  savedPlaces?: SavedPlace[];
  onSelectSaved?: (id: string) => void;
  onSelect: (location: PinnedLocation) => void;
  allowCustomInput?: boolean;
  value?: string;
  onValueChange?: (next: string) => void;
}) {
  const id = useId();
  const input = useRef<HTMLInputElement>(null);
  const [open, setOpen] = useState(false);
  const [active, setActive] = useState(-1);
  useEffect(() => {
    if (!focusToken) return;
    const frame = requestAnimationFrame(() => {
      input.current?.focus();
      input.current?.select();
      setOpen(true);
    });
    return () => cancelAnimationFrame(frame);
  }, [focusToken]);
  useEffect(() => {
    if (!shortcut) return;
    function handleShortcut(event: KeyboardEvent) {
      if (event.altKey || !(event.ctrlKey || event.metaKey) || event.key.toLowerCase() !== "k" || document.querySelector('[role="dialog"]')) return;
      if (!input.current) return;
      event.preventDefault();
      input.current.focus();
      input.current.select();
      setOpen(true);
    }
    window.addEventListener("keydown", handleShortcut);
    return () => window.removeEventListener("keydown", handleShortcut);
  }, [shortcut]);
  useEffect(() => {
    if (active >= 0) document.getElementById(id + "-" + active)?.scrollIntoView?.({ block: "nearest" });
  }, [active, id]);
  const [internalQuery, setInternalQuery] = useState("");
  const isControlled = allowCustomInput && value !== undefined;
  const query = isControlled ? value : internalQuery;
  const setQuery = (next: string) => {
    if (!isControlled) setInternalQuery(next);
    onValueChange?.(next);
  };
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

  const provider = autocomplete || geocoding;
  if (!provider && !savedPlaces.length && !allowCustomInput) return null;
  const matches = savedPlaces.filter(({ location }) =>
    [location.name, location.address].some(value => value?.toLowerCase().includes(text.toLowerCase())));
  const options: {location: PinnedLocation; savedId?: string}[] = [
    ...matches.map(item => ({location: item.location, savedId: item.id})),
    ...(state?.results ?? []).map(location => ({ location })),
  ];
  const pending = !state && text.length >= 2 && (committed || autocomplete);
  const status = pending
    ? "Searching..."
    : state?.status || (!provider && !matches.length && !allowCustomInput ? "No saved places found." : "");
  const expanded = open && Boolean(options.length || status);
  const attribution = Array.from(new Set(options.flatMap(({ location }) => location.metadata?.attribution ?? [])));

  function clear() {
    setActive(-1);
    setQuery("");
    setState(undefined);
    setCommitted(undefined);
  }
  function select(index: number) {
    const option = options[index];
    if (!option) return;
    if (option.savedId && onSelectSaved) onSelectSaved(option.savedId);
    else onSelect(option.location);
    if (allowCustomInput) {
      setActive(-1);
      setState(undefined);
      setCommitted(undefined);
      setQuery(option.location.address || option.location.name);
    } else {
      clear();
    }
    setOpen(false);
  }
  function search() {
    if (text.length < 2 || !provider) return;
    setOpen(true);
    setActive(-1);
    setState(undefined);
    setCommitted({ query: text });
  }

  return (
    <div className="place-search" onBlur={event => {
      if (!event.currentTarget.contains(event.relatedTarget)) { setOpen(false); setActive(-1); }
    }}>
      <label className={hideLabel ? "sr-only" : "field-label"} htmlFor={id}>{label}</label>
      <div className="place-search-input">
        <button type="button" className="search-submit" aria-label="Search" onClick={() => { input.current?.focus(); search(); }}>
          <SearchIcon size={19}/>
        </button>
        <input ref={input} data-initial-focus={shortcut ? undefined : true} id={id} role="combobox" aria-autocomplete="list" aria-expanded={expanded}
          aria-activedescendant={expanded && options[active] ? id + "-" + active : undefined}
          type="text" className="input" autoComplete="off" maxLength={160} aria-controls={id + "-results"}
          placeholder={placeholder ?? (provider ? "Search for a place or address" : "Search saved places")} value={query}
          onFocus={() => setOpen(true)} onClick={() => setOpen(true)}
          onChange={event => {
            setActive(-1);
            setState(undefined);
            setCommitted(undefined);
            setQuery(event.target.value);
            setOpen(true);
          }}
          onKeyDown={event => {
            if (event.nativeEvent.isComposing) return;
            if (event.key === "ArrowDown" || event.key === "ArrowUp") {
              event.preventDefault();
              setOpen(true);
              if (!options.length) return;
              const down = event.key === "ArrowDown";
              setActive(active < 0 ? (down ? 0 : options.length - 1) : (active + (down ? 1 : -1) + options.length) % options.length);
            } else if (event.key === "Enter") {
              event.preventDefault();
              if (expanded && options[active]) select(active);
              else search();
            } else if (event.key === "Escape" && (open || query)) {
              event.preventDefault();
              clear();
              setOpen(false);
              input.current?.blur();
            }
          }}
        />
        {query ? <button type="button" className="search-clear" aria-label="Clear search" onClick={() => { clear(); input.current?.focus(); }}><CloseIcon size={16}/></button>
          : shortcut && <kbd>Ctrl + K</kbd>}
      </div>
      <div className="search-matches" hidden={!expanded}>
        {status && <p className="field-hint" role="status">{status}</p>}
        <ul className="place-results" role="listbox" aria-label="Place results" id={id + "-results"}>
          {expanded && options.map(({location, savedId}, index) => (
            <li role="presentation" key={savedId ?? index}>
              <button type="button" role="option" aria-selected={active === index} id={id + "-" + index}
                className="place-result" tabIndex={-1} onMouseDown={event => event.preventDefault()}
                onClick={() => select(index)}>
                {savedId ? <BookmarkIcon size={18} /> : <MapPinIcon size={18}/>}
                <span><strong>{location.name}</strong>{location.address && <span>{location.address}</span>}</span>
                <i aria-hidden="true" />
              </button>
            </li>
          ))}
        </ul>
        {expanded && attribution.length > 0 && <Attribution labels={attribution} />}
      </div>
    </div>
  );
}
