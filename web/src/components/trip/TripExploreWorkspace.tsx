import { useMemo, useState } from "react";
import type { IllucApiClient } from "../../api/client";
import type { ExploreQuery } from "../../api/explore";
import type { MapsConfig, TripSnapshot, TripWeatherResponse } from "../../api/types";
import type { TripDaySlot } from "../../lib/dates";
import { findExploreGaps, type ExploreAnchor, type ExploreGap } from "../../lib/exploreGaps";
import {
  filterExploreItems,
  isForecastRainy,
  unplannedSavedFallback,
  type ExploreFilter,
  type ExploreItem,
} from "../../lib/exploreModel";
import { useExploreActions } from "../../lib/useExploreActions";
import { useTripExplore } from "../../lib/useTripExplore";
import { BookmarkIcon } from "../Icons";
import { ListMapSwitch } from "./ListMapSwitch";
import { ExploreMap, type ExploreCamera } from "./ExploreMap";
import { ExploreControls } from "./ExploreControls";
import { ExploreResults } from "./ExploreResults";

export interface TripExploreWorkspaceProps {
  active: boolean;
  api: IllucApiClient;
  tripId: string;
  snapshot: TripSnapshot;
  indoorRequest?: number;
  anchor?: ExploreAnchor;
  onAnchorChange: (anchor?: ExploreAnchor) => void;
  onSelectDay: (day: string) => void;
  days: TripDaySlot[];
  selectedDay: string;
  online: boolean;
  canEdit: boolean;
  config?: MapsConfig;
  configError?: string;
  retryConfig: () => void;
  mapOpen: boolean;
  basemap: boolean;
  wide: boolean;
  phoneView: "list" | "map";
  onPhoneViewChange: (view: "list" | "map") => void;
  onShowMap: () => void;
  onHideMap: () => void;
  initialCamera?: ExploreCamera | null;
  onCameraSnapshotChange?: (snapshot: ExploreCamera) => void;
  weather?: TripWeatherResponse | null;
  legsByPairKey: ReadonlyMap<string, import("../../lib/useDayTravel").TravelLeg>;
  onSnapshotChange: (snapshot: TripSnapshot) => void;
  onAddToDay: (
    suggestion: ExploreItem,
    dayDate: string,
    position?: number,
  ) => void;
  onSetDates: () => void;
  onGoToSaved: () => void;
}

export function TripExploreWorkspace({
  active,
  api,
  tripId,
  snapshot,
  indoorRequest = 0,
  anchor,
  onAnchorChange,
  onSelectDay,
  days,
  selectedDay,
  online,
  canEdit,
  config,
  configError,
  retryConfig,
  mapOpen,
  basemap,
  wide,
  phoneView,
  onPhoneViewChange,
  onShowMap,
  onHideMap,
  initialCamera,
  onCameraSnapshotChange,
  weather,
  legsByPairKey,
  onSnapshotChange,
  onAddToDay,
  onSetDates,
  onGoToSaved,
}: TripExploreWorkspaceProps) {
  const showMap = active && config?.style.mode !== "disabled" && mapOpen && basemap && (wide || phoneView === "map");
  const [lastDay, setLastDay] = useState<string>();
  const scope = selectedDay !== "all" ? "day" : "destination";
  const preferredDay = scope === "day" ? selectedDay : lastDay;
  const dayDate = days.find((day) => day.date === preferredDay)?.date ?? days[0]?.date ?? "";
  const [filters, setFilters] = useState<ExploreFilter[]>([]);
  const [selectedKey, setSelectedKey] = useState<string>();
  const [lastIndoorRequest, setLastIndoorRequest] = useState(0);
  if (indoorRequest !== lastIndoorRequest) {
    setFilters(["indoor"]);
    setSelectedKey(undefined);
    setLastIndoorRequest(indoorRequest);
  }
  const {
    pendingKey, dismissalOverrides, actionError, actionMessage,
    save, dismiss, resetFeedback,
  } = useExploreActions(api, snapshot, onSnapshotChange);

  const selectedWeatherDate = scope === "day" ? dayDate : "";
  const selectedWeather = weather?.days.find((day) => day.date === selectedWeatherDate);
  const rainy = isForecastRainy(selectedWeather);
  const effectiveDate = scope === "day" && dayDate ? dayDate : undefined;
  const daySlot = days.find((day) => day.date === dayDate);
  const anchorStop = scope === "day" && !anchor?.beforeStopId && anchor?.date === dayDate
    ? daySlot?.stops.find((stop) => stop.id === anchor.stopId)
    : undefined;
  const gaps = useMemo(
    () => (scope === "day" ? findExploreGaps(daySlot, legsByPairKey) : []),
    [daySlot, legsByPairKey, scope],
  );
  const gap = gaps.find((candidate) =>
    candidate.date === anchor?.date &&
    candidate.afterStop.id === anchor.stopId &&
    candidate.beforeStop.id === anchor.beforeStopId,
  );
  const anchorStopId = anchorStop?.id;
  const query = useMemo<ExploreQuery>(
    () => ({
      date: effectiveDate,
      afterStopId: gap?.afterStop.id ?? anchorStopId,
      beforeStopId: gap?.beforeStop.id,
      rainy,
    }),
    [anchorStopId, effectiveDate, gap?.afterStop.id, gap?.beforeStop.id, rainy],
  );
  const result = useTripExplore({
    active,
    api,
    online,
    query,
    revision: snapshot.trip.revision,
    tripId,
  });

  const fallbackItems = useMemo(() => result.error ? unplannedSavedFallback(snapshot) : [], [snapshot, result.error]);
  const serverItems = useMemo<ExploreItem[]>(
    () => {
      const overrides = dismissalOverrides.revision === snapshot.trip.revision
        ? dismissalOverrides.values
        : {};
      return (result.response?.results ?? []).map((item) => ({
        ...item,
        dismissed: overrides[item.key] ?? item.dismissed,
      }));
    },
    [dismissalOverrides, result.response, snapshot.trip.revision],
  );
  const rawItems = result.error ? fallbackItems : serverItems;
  const items = useMemo(() => filterExploreItems(rawItems, filters), [filters, rawItems]);
  const selectedItem = items.find((item) => item.key === selectedKey);
  function toggleFilter(filter: ExploreFilter) {
    setFilters((current) =>
      current.includes(filter)
        ? current.filter((value) => value !== filter)
        : [...current, filter],
    );
  }

  function add(item: ExploreItem) {
    if (!dayDate) {
      onSetDates();
      return;
    }
    onAddToDay(item, dayDate, gap?.position ?? (anchorStop ? anchorStop.position + 1 : undefined));
  }

  function selectGap(next: ExploreGap) {
    onAnchorChange(
      anchor?.stopId === next.afterStop.id && anchor.beforeStopId === next.beforeStop.id
        ? undefined
        : { date: next.date, stopId: next.afterStop.id, beforeStopId: next.beforeStop.id },
    );
    setSelectedKey(undefined);
    resetFeedback();
  }

  return (
    <section
      aria-label="Explore places"
      hidden={!active}
      style={{ display: active ? undefined : "none" }}
      className="relative flex min-h-0 flex-1 flex-col overflow-hidden bg-canvas text-text-primary"
      data-explore-revision={snapshot.trip.revision}
    >
      <div className="flex min-h-0 flex-1 min-[960px]:mx-[var(--plan-gutter)] min-[960px]:mt-[var(--plan-content-top)] min-[960px]:mb-[var(--plan-gutter)] min-[960px]:overflow-hidden min-[960px]:rounded-[var(--plan-panel-radius)] min-[960px]:border min-[960px]:border-solid min-[960px]:border-divider min-[960px]:shadow-card">
        <aside
          className={`min-h-0 min-w-0 overflow-y-auto overscroll-contain bg-surface ${wide && showMap ? "w-[min(44%,524px)]" : showMap ? "hidden" : "mx-auto w-full max-w-[760px]"}`}
          aria-label="Explore suggestions"
        >
          <ExploreControls
            title={snapshot.trip.destination?.name ? `Explore ${snapshot.trip.destination.name}` : "Explore"}
            scope={scope}
            days={days}
            dayDate={dayDate}
            anchorTitle={anchorStop?.title}
            gaps={gaps}
            gap={gap}
            filters={filters}
            rainy={rainy}
            canEdit={canEdit}
            changeScope={(nextScope, date) => {
              resetFeedback();
              setLastDay(date ?? dayDate);
              const nextDay = nextScope === "day" ? date ?? dayDate : "all";
              if (nextDay !== selectedDay) onSelectDay(nextDay);
              onAnchorChange(undefined);
              setSelectedKey(undefined);
            }}
            selectGap={selectGap}
            toggleFilter={toggleFilter}
            onSetDates={onSetDates}
            showMap={showMap}
            onToggleMap={wide && config?.style.mode !== "disabled" ? (showMap ? onHideMap : onShowMap) : undefined}
          />
          <div className="px-4 pb-5 min-[960px]:px-6 min-[960px]:pb-6">
            {result.loading && (
              <div className="flex min-h-28 items-center justify-center gap-2 text-[0.875rem] text-text-secondary" role="status" aria-live="polite">
                <span className="size-4 motion-safe:animate-spin rounded-full border-2 border-solid border-divider border-t-text-primary" />
                Finding ideas for this view…
              </div>
            )}
            {result.error && (
              <div className="mb-3 rounded-2xl border border-solid border-divider bg-surface-subtle px-3.5 py-3 text-[0.8125rem] leading-[1.45]" role="status">
                <p className="m-0 font-semibold text-text-primary">Explore suggestions are unavailable.</p>
                <p className="mt-1 mb-2 text-text-secondary">{result.error}</p>
                <button type="button" className="inline-flex min-h-9 items-center gap-1.5 rounded-pill border border-solid border-divider bg-surface px-3 text-[0.75rem] font-semibold text-text-primary" onClick={onGoToSaved}><BookmarkIcon size={14} /> Open Saved</button>
              </div>
            )}
            {result.response?.partial && (
              <p className="mb-3 rounded-xl border border-solid border-divider px-3 py-2 text-[0.75rem] leading-[1.4] text-text-secondary" role="status">Some providers could not return suggestions. Available ideas are shown below.</p>
            )}
            {actionError && <p className="mb-3 rounded-xl border border-solid border-divider bg-surface-subtle px-3 py-2 text-[0.8125rem] text-text-primary" role="alert">{actionError}</p>}
            {actionMessage && <p className="mb-3 rounded-xl border border-solid border-divider px-3 py-2 text-[0.8125rem] text-text-secondary" role="status">{actionMessage}</p>}

            {selectedItem && (
              <div className="mb-3 flex flex-wrap items-center justify-between gap-2 rounded-xl bg-surface-subtle px-3 py-2 text-[0.75rem] text-text-secondary" aria-live="polite">
                <span className="min-w-0 truncate">Selected: <strong className="text-text-primary">{selectedItem.location.name}</strong></span>
                <button type="button" className="min-h-8 rounded-pill border border-solid border-divider bg-surface px-2.5 text-[0.6875rem] font-semibold text-text-primary" onClick={() => setSelectedKey(undefined)}>Clear selection</button>
              </div>
            )}

            {!result.loading && (
              <ExploreResults
                items={items}
                filtered={filters.length > 0}
                onClearFilters={() => setFilters([])}
                selectedKey={selectedKey}
                rainy={rainy}
                canEdit={canEdit}
                busy={Boolean(pendingKey) || !online}
                onSelect={(item) => {
                  setSelectedKey(item.key);
                  if (config?.style.mode === "disabled") return;
                  if (!mapOpen || !basemap) onShowMap();
                  if (!wide) onPhoneViewChange("map");
                }}
                onDismiss={(item) => void dismiss(item, !item.dismissed)}
                onSave={save}
                onAdd={add}
              />
            )}
          </div>
        </aside>
        {showMap && (
          <ExploreMap
            snapshot={snapshot}
            config={config}
            configError={configError}
            retryConfig={retryConfig}
            initialCamera={initialCamera}
            onCameraSnapshotChange={onCameraSnapshotChange}
            items={items}
            selectedItem={selectedItem}
            onSelect={(key) => {
              setSelectedKey(key);
              if (!wide) onPhoneViewChange("list");
              requestAnimationFrame(() => document.getElementById(`explore-item-${key}`)?.scrollIntoView({ block: "center" }));
            }}
          />
        )}
      </div>

      {!wide && config?.style.mode !== "disabled" && (
        <div className="flex flex-none justify-center bg-surface pt-2 pb-[max(12px,env(safe-area-inset-bottom))]">
          <ListMapSwitch
            label="Explore view"
            view={showMap ? "map" : "list"}
            onChange={(view) => {
              if (view === "map" && (!mapOpen || !basemap)) onShowMap();
              onPhoneViewChange(view);
            }}
          />
        </div>
      )}
    </section>
  );
}
