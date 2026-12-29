import { useEffect, useId, useMemo, useRef, useState } from "react";
import type { IllucApiClient } from "../../api/client";
import type { MapsConfig, PinnedLocation, SavedPlace } from "../../api/types";
import { mapError, type Coordinates, type MapBounds } from "../../lib/maps";
import {
  boundsAroundPoint,
  mergeSavedAndProviderResults,
  viewportToScopeArea,
  type ActiveSearchScope,
  type ResolvedTripSearchScope,
  type SearchScopeArea,
} from "../../lib/searchScope";
import { BookmarkIcon, CloseIcon, MapPinIcon, SearchIcon } from "../Icons";
import { btnLinkClass, fieldErrorClass, fieldHintClass, fieldLabelClass, inputClass } from "../uiClasses";
import { Attribution } from "./Attribution";
import { placeResultBaseClass, placeResultsClass } from "./mapUiClasses";

const searchMatchesClass =
  "search-matches max-h-[min(48dvh,420px)] overflow-y-auto p-1 bg-surface rounded-2xl [.plan-top-bar_&]:absolute " +
  "[.plan-top-bar_&]:w-full [.plan-top-bar_&]:top-[calc(100%_+_8px)] [.plan-top-bar_&]:p-2 [.plan-top-bar_&]:border " +
  "[.plan-top-bar_&]:border-solid [.plan-top-bar_&]:border-divider [.plan-top-bar_&]:shadow-dialog " +
  "[&_.field-hint]:p-2.5 [&>.map-attribution]:px-3.5 [&>.map-attribution]:pt-1.5 [&>.map-attribution]:pb-1 " +
  "[&_.place-results_li]:border-0 [&_.place-results_li]:p-0.5";

const placeResultClass =
  `${placeResultBaseClass} grid grid-cols-[20px_minmax(0,1fr)_16px] gap-3 items-center ` +
  "[&_i]:w-4 [&_i]:h-4 [&_i]:border [&_i]:border-solid [&_i]:border-current [&_i]:rounded-[50%] " +
  "[&[aria-selected=true]_i]:border-5 [&[aria-selected=true]_i]:border-solid [&[aria-selected=true]_i]:border-current";

const searchScopeBarClass =
  "flex flex-wrap items-center gap-1.5 mt-1.5 text-[0.78rem] " +
  "[.plan-top-bar_&]:mt-0 [.plan-top-bar_&]:pt-0.5 [.plan-top-bar_&]:px-2 [.plan-top-bar_&]:pb-1";

function searchScopeChipClass(selected: boolean): string {
  return (
    "inline-flex items-center min-h-7 px-2.5 py-0.5 rounded-pill border border-solid font-[inherit] cursor-pointer " +
    (selected ? "bg-action text-on-action border-action" : "border-divider bg-surface text-text-primary")
  );
}

const placeSearchInputClass =
  "flex items-stretch gap-1.5 [&_.btn]:flex-none [&_.btn]:min-h-10 " +
  "[@media_(max-width:_520px)]:[&_.btn]:max-w-[48%] [@media_(max-width:_520px)]:[&_.btn]:whitespace-normal [@media_(max-width:_520px)]:[&_.btn]:text-center " +
  "[.place-search_&]:flex [.place-search_&]:items-center [.place-search_&]:gap-0 [.place-search_&]:bg-surface " +
  "[.place-search_&]:border [.place-search_&]:border-solid [.place-search_&]:border-divider " +
  "[.place-search_&]:rounded-[14px] [.place-search_&]:px-1.5 [.place-search_&]:py-0 [.place-search_&]:min-h-13 " +
  "focus-within:[box-shadow:inset_0_0_0_1px_currentColor] focus-within:border-current " +
  "[.place-search_&_.input]:min-w-0 [.place-search_&_.input]:flex-1 [.place-search_&_.input]:px-1 " +
  "[.place-search_&_.input]:py-0 [.place-search_&_.input]:border-0 [.place-search_&_.input]:outline-none " +
  "[.place-search_&_.input]:shadow-none [.place-search_&_.input]:bg-transparent [&_button]:border-0 " +
  "[&_button]:text-inherit [&_button]:bg-transparent [&_button]:w-10 [&_button]:h-10.5 [&_button]:grid " +
  "[&_button]:place-items-center [.plan-top-bar_&]:rounded-[32px] " +
  "[.plan-top-bar_&]:shadow-card [.plan-top-bar_&]:border-transparent [.plan-top-bar_&:focus-within]:border-current " +
  "place-search-input [.plan-stage--island_&]:min-h-[var(--plan-control-size)] [.plan-stage--island_&]:px-2 " +
  "[.plan-stage--island_&]:bg-[var(--plan-floating-bg)] [.plan-stage--island_&]:border-[var(--plan-floating-border)] " +
  "[.plan-stage--island_&]:backdrop-filter-[blur(var(--glass-blur))_saturate(120%)] " +
  "[.plan-stage--island_&:focus-within]:border-text-primary [.plan-stage--island_&_.input]:min-h-11 " +
  "[.plan-stage--island_&_.input]:text-[1rem] [.plan-stage--island_&_.input]:text-ellipsis";

const shortcutKeyClass =
  "font-medium text-[.78rem] font-sans text-text-secondary bg-surface-subtle border border-solid border-divider " +
  "rounded-[7px]";

const mapSearchShortcutsClass =
  "flex flex-none gap-[5px] [padding-inline:4px_8px] " +
  "[.plan-stage--island[data-wide-map-controls=true]_&]:hidden " +
  "[@media_(max-width:_959px)]:[.plan-stage--island_&]:hidden";

interface SearchState {
  results: PinnedLocation[];
  error?: string;
  empty?: boolean;
}

export function LocationSearch({
  api,
  capabilities,
  bias,
  scope,
  getViewportBounds,
  initialScope,
  label = "Search places",
  placeholder,
  hideLabel = false,
  focusToken,
  onSelect,
  shortcut = false,
  showPlatformShortcuts = false,
  savedPlaces = [],
  onSelectSaved,
  allowCustomInput = false,
  value,
  onValueChange,
}: {
  api: IllucApiClient;
  capabilities?: MapsConfig["capabilities"];
  bias?: Coordinates | null;
  scope?: ResolvedTripSearchScope;
  getViewportBounds?: () => MapBounds | null;
  initialScope?: ActiveSearchScope;
  label?: string;
  placeholder?: string;
  hideLabel?: boolean;
  focusToken?: number;
  shortcut?: boolean;
  showPlatformShortcuts?: boolean;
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
      if (
        event.altKey ||
        !(event.ctrlKey || event.metaKey) ||
        event.key.toLowerCase() !== "k" ||
        document.querySelector('[role="dialog"]')
      ) {
        return;
      }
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
    if (active >= 0) {
      document.getElementById(id + "-" + active)?.scrollIntoView?.({ block: "nearest" });
    }
  }, [active, id]);

  const [internalQuery, setInternalQuery] = useState("");
  const isControlled = allowCustomInput && value !== undefined;
  const query = isControlled ? value : internalQuery;

  const scopeDefaultId = scope?.defaultArea?.id ?? "";
  const [overrideState, setOverrideState] = useState<{
    forDefaultId: string;
    scope: ActiveSearchScope;
  } | null>(() => (initialScope ? { forDefaultId: scopeDefaultId, scope: initialScope } : null));

  const activeOverride =
    overrideState &&
    (overrideState.forDefaultId === scopeDefaultId ||
      (overrideState.scope.mode === "area" && overrideState.scope.area.kind === "viewport"))
      ? overrideState.scope
      : null;

  const fallbackArea: SearchScopeArea | null = useMemo(() => {
    if (scope?.defaultArea) return scope.defaultArea;
    if (!bias) return null;
    return {
      id: `bias:${bias[0]},${bias[1]}`,
      label: "Trip area",
      center: bias,
      bounds: boundsAroundPoint(bias),
      kind: "destination",
    };
  }, [scope?.defaultArea, bias]);

  const effectiveScope: ActiveSearchScope = useMemo(() => {
    if (activeOverride) return activeOverride;
    if (fallbackArea) return { mode: "area", area: fallbackArea };
    return { mode: "anywhere" };
  }, [activeOverride, fallbackArea]);

  const activeArea = effectiveScope.mode === "area" ? effectiveScope.area : null;
  const scopeKey =
    effectiveScope.mode === "anywhere"
      ? "anywhere"
      : `${effectiveScope.area.id}:${effectiveScope.area.bounds.west},${effectiveScope.area.bounds.south},${effectiveScope.area.bounds.east},${effectiveScope.area.bounds.north}`;

  const [committed, setCommitted] = useState<{ query: string; scopeKey: string }>();
  const [state, setState] = useState<SearchState>();
  const autocomplete = capabilities?.autocomplete;
  const geocoding = capabilities?.geocoding;
  const committedQuery = committed?.query;
  const committedScopeKey = committed?.scopeKey;
  const text = query.trim();

  const reqLat = activeArea ? activeArea.center[1] : undefined;
  const reqLng = activeArea ? activeArea.center[0] : undefined;
  const reqWest = activeArea ? activeArea.bounds.west : undefined;
  const reqSouth = activeArea ? activeArea.bounds.south : undefined;
  const reqEast = activeArea ? activeArea.bounds.east : undefined;
  const reqNorth = activeArea ? activeArea.bounds.north : undefined;

  useEffect(() => {
    if (text.length < 2 || (!committed && !autocomplete)) return;
    if (committed && (committedQuery !== text || committedScopeKey !== scopeKey)) return;
    const controller = new AbortController();
    const timeout = window.setTimeout(
      () => {
        void api
          .searchMapLocations(
            committed && geocoding ? "geocode" : "autocomplete",
            {
              q: text,
              latitude: reqLat,
              longitude: reqLng,
              west: reqWest,
              south: reqSouth,
              east: reqEast,
              north: reqNorth,
              limit: 8,
            },
            controller.signal,
          )
          .then(({ results }) => {
            if (!controller.signal.aborted) {
              setState({ results, empty: results.length === 0 });
            }
          })
          .catch((error: unknown) => {
            if (!controller.signal.aborted) {
              setState({ results: [], error: mapError(error) });
            }
          });
      },
      committed ? 0 : 300,
    );
    return () => {
      window.clearTimeout(timeout);
      controller.abort();
    };
  }, [
    api,
    text,
    committed,
    committedQuery,
    committedScopeKey,
    scopeKey,
    reqLat,
    reqLng,
    reqWest,
    reqSouth,
    reqEast,
    reqNorth,
    autocomplete,
    geocoding,
  ]);

  const provider = Boolean(autocomplete || geocoding);
  function searchHint() {
    if (!provider) return "Search saved places";
    if (!activeArea) return "Search anywhere";
    if (activeArea.label === "Day area") return "Search near this day’s stops";
    if (activeArea.label === "Trip area") return "Search near this trip";
    return `Search near ${activeArea.label}`;
  }

  const options = useMemo(
    () =>
      mergeSavedAndProviderResults(
        savedPlaces,
        state?.results ?? [],
        text,
        activeArea?.center ?? null,
      ),
    [savedPlaces, state?.results, text, activeArea?.center],
  );

  if (!provider && !savedPlaces.length && !allowCustomInput) return null;

  const pending = !state && text.length >= 2 && Boolean(committed || autocomplete);
  const hasError = Boolean(state?.error);
  const statusText = pending
    ? "Searching..."
    : state?.error
      ? state.error
      : state?.empty && options.length === 0
        ? activeArea
          ? `No places found near ${activeArea.label}.`
          : "No places found."
        : !provider && options.length === 0 && !allowCustomInput
          ? "No saved places found."
          : "";

  const cityChoices = scope?.cityOptions ?? (fallbackArea ? [fallbackArea] : []);
  const showScopeControls = Boolean(provider && (scope || getViewportBounds || fallbackArea));
  const expanded = open && Boolean(options.length || statusText || (showScopeControls && text.length > 0));
  const attribution = Array.from(
    new Set(options.flatMap(({ location }) => location.metadata?.attribution ?? [])),
  );

  function applyScope(next: ActiveSearchScope, triggerSearch = false) {
    setOverrideState({ forDefaultId: scopeDefaultId, scope: next });
    setActive(-1);
    setState(undefined);
    const nextKey =
      next.mode === "anywhere"
        ? "anywhere"
        : `${next.area.id}:${next.area.bounds.west},${next.area.bounds.south},${next.area.bounds.east},${next.area.bounds.north}`;
    if (triggerSearch && text.length >= 2 && provider) {
      setCommitted({ query: text, scopeKey: nextKey });
      setOpen(true);
    } else {
      setCommitted(undefined);
    }
  }

  function handleSearchThisArea() {
    const bounds = getViewportBounds?.();
    if (!bounds) return;
    applyScope({ mode: "area", area: viewportToScopeArea(bounds) }, true);
  }

  function clear() {
    setActive(-1);
    if (!isControlled) setInternalQuery("");
    onValueChange?.("");
    setState(undefined);
    setCommitted(undefined);
  }

  function select(index: number) {
    const option = options[index];
    if (!option) return;
    setActive(-1);
    setState(undefined);
    setCommitted(undefined);
    if (option.savedId && onSelectSaved) {
      onSelectSaved(option.savedId);
    } else {
      onSelect(option.location);
    }
    if (!isControlled) {
      setInternalQuery(allowCustomInput ? option.location.name : "");
    }
    setOpen(false);
  }

  function search() {
    if (text.length < 2 || !provider) return;
    setOpen(true);
    setActive(-1);
    setState(undefined);
    setCommitted({ query: text, scopeKey });
  }

  const activeScopeLabel =
    effectiveScope.mode === "anywhere" ? "Anywhere" : effectiveScope.area.label;

  return (
    <div
      className="place-search grid gap-1 min-w-0 [&_p:empty]:hidden [.plan-top-bar_&]:w-full [.plan-top-bar_&]:m-0 [.plan-top-bar_&]:relative"
      data-search-scope={activeScopeLabel}
      onBlur={(event) => {
        if (!event.currentTarget.contains(event.relatedTarget)) {
          setOpen(false);
          setActive(-1);
        }
      }}
    >
      <label className={hideLabel ? "sr-only" : fieldLabelClass} htmlFor={id}>
        {label}
      </label>
      <div className={placeSearchInputClass}>
        <button
          type="button"
          className="search-submit"
          aria-label="Search"
          onClick={() => {
            input.current?.focus();
            search();
          }}
        >
          <SearchIcon size={19} />
        </button>
        <input
          ref={input}
          data-initial-focus={shortcut ? undefined : true}
          id={id}
          role="combobox"
          aria-autocomplete="list"
          aria-expanded={expanded}
          aria-keyshortcuts={shortcut ? "Control+K Meta+K" : undefined}
          aria-activedescendant={expanded && options[active] ? id + "-" + active : undefined}
          type="text"
          className={inputClass()}
          autoComplete="off"
          maxLength={160}
          aria-controls={id + "-results"}
          placeholder={placeholder ?? searchHint()}
          value={query}
          onFocus={() => setOpen(true)}
          onClick={() => setOpen(true)}
          onChange={(event) => {
            const next = event.target.value;
            setActive(-1);
            setState(undefined);
            setCommitted(undefined);
            if (!isControlled) setInternalQuery(next);
            onValueChange?.(next);
            setOpen(true);
          }}
          onKeyDown={(event) => {
            if (event.nativeEvent.isComposing) return;
            if (event.key === "ArrowDown" || event.key === "ArrowUp") {
              event.preventDefault();
              setOpen(true);
              if (!options.length) return;
              const down = event.key === "ArrowDown";
              setActive(
                active < 0
                  ? down
                    ? 0
                    : options.length - 1
                  : (active + (down ? 1 : -1) + options.length) % options.length,
              );
            } else if (event.key === "Enter") {
              event.preventDefault();
              if (expanded && options[active]) select(active);
              else search();
            } else if (event.key === "Escape" && (open || query)) {
              event.preventDefault();
              setOpen(false);
              setActive(-1);
              if (!allowCustomInput) {
                clear();
                input.current?.blur();
              }
            }
          }}
        />
        {query ? (
          <button
            type="button"
            className="search-clear"
            aria-label="Clear search"
            onClick={() => {
              clear();
              input.current?.focus();
            }}
          >
            <CloseIcon size={16} />
          </button>
        ) : (
          shortcut && (showPlatformShortcuts ? (
            <span className={mapSearchShortcutsClass} aria-hidden="true">
              <kbd className={`${shortcutKeyClass} m-0 whitespace-nowrap px-1.5 py-1`}>⌘ K</kbd>
              <kbd className={`${shortcutKeyClass} m-0 whitespace-nowrap px-1.5 py-1`}>Ctrl K</kbd>
            </span>
          ) : <kbd className={`${shortcutKeyClass} px-2 py-[5px] mr-2.5`}>Ctrl + K</kbd>)
        )}
      </div>

      {showScopeControls && (!shortcut || open) && (
        <div className={searchScopeBarClass} role="group" aria-label="Search area">
          <span className="text-text-secondary font-semibold">In:</span>
          {cityChoices.map((city) => {
            const selected =
              effectiveScope.mode === "area" && effectiveScope.area.id === city.id;
            return (
              <button
                key={city.id}
                type="button"
                className={searchScopeChipClass(selected)}
                aria-pressed={selected}
                onMouseDown={(event) => event.preventDefault()}
                onClick={() => applyScope({ mode: "area", area: city }, true)}
              >
                {city.label}
              </button>
            );
          })}
          {getViewportBounds && (
            <button
              type="button"
              className={searchScopeChipClass(
                effectiveScope.mode === "area" && effectiveScope.area.kind === "viewport",
              )}
              aria-pressed={
                effectiveScope.mode === "area" && effectiveScope.area.kind === "viewport"
              }
              onMouseDown={(event) => event.preventDefault()}
              onClick={handleSearchThisArea}
            >
              Search this area
            </button>
          )}
          <button
            type="button"
            className={searchScopeChipClass(effectiveScope.mode === "anywhere")}
            aria-pressed={effectiveScope.mode === "anywhere"}
            onMouseDown={(event) => event.preventDefault()}
            onClick={() => applyScope({ mode: "anywhere" }, true)}
          >
            Anywhere
          </button>
        </div>
      )}

      <div className={searchMatchesClass} hidden={!expanded}>
        {statusText && (
          <div className="flex flex-wrap items-center justify-between gap-2">
            <p
              className={hasError ? fieldErrorClass : fieldHintClass}
              role={hasError ? "alert" : "status"}
            >
              {statusText}
            </p>
            {!hasError && !pending && activeArea && provider && (
              <button
                type="button"
                className={btnLinkClass()}
                onMouseDown={(event) => event.preventDefault()}
                onClick={() => applyScope({ mode: "anywhere" }, true)}
              >
                Search anywhere
              </button>
            )}
          </div>
        )}
        <ul className={placeResultsClass} role="listbox" aria-label="Place results" id={id + "-results"}>
          {expanded &&
            options.map(({ location, savedId }, index) => (
              <li
                role="presentation"
                key={savedId ?? location.metadata?.sourceId ?? `${location.name}:${location.latitude}:${location.longitude}:${index}`}
              >
                <button
                  type="button"
                  role="option"
                  aria-selected={active === index}
                  id={id + "-" + index}
                  className={placeResultClass}
                  tabIndex={-1}
                  onMouseDown={(event) => event.preventDefault()}
                  onClick={() => select(index)}
                >
                  {savedId ? <BookmarkIcon size={18} /> : <MapPinIcon size={18} />}
                  <span>
                    <strong>{location.name}</strong>
                    {location.address && <span>{location.address}</span>}
                  </span>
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
