import type { ComponentProps } from "react";
import type {
  MapsConfig,
  PinnedLocation,
  SavedPlace,
  TravelLegMode,
} from "../../../api/types";
import type { summarizeTravelTotals } from "../../../lib/schedulePlanning";
import { Attribution, MapStyleCredits } from "../../maps/Attribution";
import {
  BikeIcon,
  BookmarkIcon,
  CarIcon,
  CheckIcon,
  ClockIcon,
  WalkIcon,
} from "../../Icons";
import { PlanMapInspector } from "./PlanMapInspector";
import type { PlaceToast } from "./types";
import {
  planCreditDisclosureClass,
  planDockToastClass,
  planDockToastUndoClass,
  planMapCreditsClass,
  planMapFooterClass,
  planMapSummaryPillClass,
} from "./planWorkspaceClasses";

export function PlanMapCredits({
  showMapControls,
  mapCredits,
  style,
  travelCredits,
  exploreResults,
  useIndexStyle,
  embedded,
}: {
  showMapControls: boolean;
  mapCredits: boolean;
  style?: MapsConfig["style"];
  travelCredits: string[];
  exploreResults: PinnedLocation[];
  useIndexStyle: boolean;
  embedded?: boolean;
}) {
  if (!showMapControls || !mapCredits || !style) return null;
  return (
    <div className={embedded
      ? "relative flex flex-wrap items-center justify-center gap-x-2 px-1 text-center text-[0.6875rem] text-text-secondary [&_.map-attribution]:m-0 [&_.map-attribution]:text-inherit"
      : planMapCreditsClass} aria-label="Map attribution">
      <Attribution
        labels={[
          ...(style.attribution ?? []),
          ...travelCredits,
          ...exploreResults.flatMap(
            (result) => result.metadata?.attribution ?? [],
          ),
        ]}
      />
      {style.mode === "openfreemap" && (
        <details className={planCreditDisclosureClass}>
          <summary>Map credits</summary>
          <MapStyleCredits dark={useIndexStyle} />
        </details>
      )}
    </div>
  );
}

export function PlanMapFooter({
  showMapControls,
  saveToast,
  setSaveToast,
  canEdit,
  busy,
  online,
  savedPlaces,
  setCollectionsForPlace,
  handleUndoToast,
  inspectorOpen,
  isSavedMode,
  filteredCount,
  savedSummaryLabel,
  wide,
  leftOpen,
  visibleTravelTotals,
  inspectorProps,
}: {
  showMapControls: boolean;
  saveToast: PlaceToast | null;
  setSaveToast: (toast: PlaceToast | null) => void;
  canEdit: boolean;
  busy: boolean;
  online: boolean;
  savedPlaces: SavedPlace[];
  setCollectionsForPlace: (place: SavedPlace | null) => void;
  handleUndoToast: () => void;
  inspectorOpen: boolean;
  isSavedMode: boolean;
  filteredCount: number;
  savedSummaryLabel: string;
  wide: boolean;
  leftOpen: boolean;
  visibleTravelTotals: {
    totals: ReturnType<typeof summarizeTravelTotals>;
    summary: string;
  } | null;
  inspectorProps: ComponentProps<typeof PlanMapInspector>;
}) {
  if (!showMapControls) return null;

  return (
    <div className={planMapFooterClass}>
      {saveToast && (
        <div className={planDockToastClass} role="status">
          <CheckIcon size={16} />
          <span>{saveToast.message}</span>
          {saveToast.kind === "saved" && canEdit && (
            <button
              type="button"
              className={planDockToastUndoClass}
              disabled={busy || !online}
              onClick={() => {
                const savedItem = savedPlaces.find(
                  (item) => item.id === saveToast.savedPlaceId,
                );
                if (savedItem) {
                  setCollectionsForPlace(savedItem);
                  setSaveToast(null);
                }
              }}
            >
              Add to collection
            </button>
          )}
          <button
            type="button"
            className={planDockToastUndoClass}
            disabled={busy || !online}
            onClick={handleUndoToast}
          >
            Undo
          </button>
        </div>
      )}

      {!inspectorOpen && !saveToast && isSavedMode && filteredCount > 0 && (
        <div className={`${planMapSummaryPillClass} tabular-nums`} role="status">
          <BookmarkIcon size={15} />
          <span>
            {savedSummaryLabel} · {filteredCount}{" "}
            {filteredCount === 1 ? "place" : "places"}
          </span>
        </div>
      )}

      {!inspectorOpen &&
        !saveToast &&
        (!wide || !leftOpen) &&
        visibleTravelTotals && (
          <div className={`${planMapSummaryPillClass} tabular-nums`} role="status">
            <TravelSummaryIcon mode={visibleTravelTotals.totals.singleMode} />
            <span>{visibleTravelTotals.summary}</span>
          </div>
        )}

      <PlanMapInspector {...inspectorProps} />
    </div>
  );
}

function TravelSummaryIcon({ mode }: { mode: TravelLegMode | null }) {
  if (mode === "cycling") return <BikeIcon size={15} />;
  if (mode === "driving") return <CarIcon size={15} />;
  if (mode === "walking") return <WalkIcon size={15} />;
  return <ClockIcon size={15} />;
}
