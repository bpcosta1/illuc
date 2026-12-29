import type { Dispatch,SetStateAction } from "react";
import type {
PlaceCollection,
PlaceEnrichment,
SavedPlace,
TripSnapshot,
} from "../../../api/types";
import type { TripDaySlot } from "../../../lib/dates";
import { resolveSavedPlaceImageUrl } from "../../../lib/mapPinLayout";
import { resolvePoiVisual } from "../../../lib/mapPoi";
import { buildDirectionsHandoff } from "../../../lib/maps";
import {
formatPlaceSubtitle,
formatPlannedVisitChip,
type PlannedPlaceMatch,
} from "../../../lib/savedPlaces";
import { useTheme } from "../../../lib/theme";
import { CheckIcon,FolderIcon,LinkIcon,PoiSymbolIcon } from "../../Icons";
import { PlaceThumbnail } from "../../maps/PlaceThumbnail";
import {
SavedPlaceActionsMenu,
SavedPlaceDayPicker,
} from "../SavedPlaceControls";
import type { TripPlanWorkspaceProps } from "../TripPlanWorkspace";
import type { DeletePlace,EditPlace } from "./types";

const savedPlaceSuggestPillClass =
  "inline-flex items-center gap-[5px] min-h-8 px-[11px] py-0 border border-dashed border-divider rounded-pill " +
  "bg-transparent text-text-secondary text-[0.78125rem] font-semibold whitespace-nowrap " +
  "[&:hover:not(:disabled)]:bg-surface-subtle [&:hover:not(:disabled)]:text-text-primary";

const savedSplitRowClass =
  "saved-split-row -mx-2.5 flex items-start gap-3 rounded-2xl px-2.5 py-3 border-b [border-bottom-style:solid] " +
  "border-b-divider [transition:background-color_var(--transition-fast)] last:border-b-0 [&:hover]:bg-surface-subtle";

const savedPlaceInlinePlannedClass =
  "-ml-2 inline-flex items-center gap-[5px] px-2 py-[3px] border-0 rounded-lg text-[0.8125rem] font-semibold " +
  "text-[#2d6843] bg-transparent [transition:background-color_var(--transition-fast)] [&:hover]:bg-[#edf6ee] " +
  "[[data-resolved-theme=dark]_&]:text-[#84dfa2] [[data-resolved-theme=dark]_&:hover]:bg-[rgba(68,179,108,0.16)]";

interface SavedPlaceRowProps {
  selectedSavedPlace: SavedPlace | undefined;
  item: SavedPlace;
  online: TripPlanWorkspaceProps["online"];
  days: TripDaySlot[];
  stopEnrichmentCache: Record<string, PlaceEnrichment>;
  savedEnrichmentCache: Record<string, PlaceEnrichment>;
  directionsProvider: ReturnType<typeof useTheme>["directionsProvider"];
  selectPin: (id: string) => void;
  activeCollection: PlaceCollection | null;
  placeCollections: PlaceCollection[];
  plannedMatches: PlannedPlaceMatch[];
  onViewStopInItinerary: TripPlanWorkspaceProps["onViewStopInItinerary"];
  canEdit: boolean;
  suggestedMatches: PlannedPlaceMatch[];
  busy: boolean;
  handleLinkSuggestedStop: (
    target: SavedPlace,
    match: PlannedPlaceMatch,
  ) => void;
  handleAddSavedPlaceToDay: (
    target: SavedPlace,
    dayDate: string,
    copyNotes?: boolean,
  ) => void;
  setTargetDay: Dispatch<SetStateAction<string>>;
  defaultDay: string;
  setCopyNoteOnAdd: Dispatch<SetStateAction<boolean>>;
  setAddingSaved: Dispatch<SetStateAction<SavedPlace | undefined>>;
  mapOpen: boolean;
  setCollectionsForPlace: Dispatch<SetStateAction<SavedPlace | null>>;
  handleRemoveFromCollection: (
    target: SavedPlace,
    collection: PlaceCollection,
  ) => void;
  setEditorMessage: Dispatch<SetStateAction<string>>;
  setEdit: Dispatch<SetStateAction<EditPlace | undefined>>;
  snapshot: TripSnapshot;
  setDeleting: Dispatch<SetStateAction<DeletePlace | undefined>>;
}

export function SavedPlaceRow({
  selectedSavedPlace,
  item,
  online,
  days,
  stopEnrichmentCache,
  savedEnrichmentCache,
  directionsProvider,
  selectPin,
  activeCollection,
  placeCollections,
  plannedMatches,
  onViewStopInItinerary,
  canEdit,
  suggestedMatches,
  busy,
  handleLinkSuggestedStop,
  handleAddSavedPlaceToDay,
  setTargetDay,
  defaultDay,
  setCopyNoteOnAdd,
  setAddingSaved,
  mapOpen,
  setCollectionsForPlace,
  handleRemoveFromCollection,
  setEditorMessage,
  setEdit,
  snapshot,
  setDeleting,
}: SavedPlaceRowProps) {
  const isSelected = selectedSavedPlace?.id === item.id;
  const subtitle = formatPlaceSubtitle(item.location);
  const visual = resolvePoiVisual(item.location.metadata?.category);
  const savedImageUrl = resolveSavedPlaceImageUrl(item, {
    online,
    days,
    stopEnrichmentCache,
    savedEnrichmentCache,
  });
  const directionsUrl =
    buildDirectionsHandoff(
      item.location,
      undefined,
      "walking",
      directionsProvider,
    )?.url ?? null;
  return (
    <li
      key={item.id}
      className={`${savedSplitRowClass} ${isSelected ? "border-b-transparent bg-surface-subtle" : ""}${
        savedImageUrl ? " saved-split-row--has-photo" : ""
      }`}
    >
      <div className="flex-1 min-w-0 flex flex-col gap-1.75">
        <button
          type="button"
          className="flex w-full cursor-pointer items-start gap-3 p-0 text-left text-inherit bg-transparent border-0"
          aria-pressed={isSelected}
          onClick={() => selectPin(`saved:${item.id}`)}
        >
          <PlaceThumbnail
            src={savedImageUrl}
            alt={item.location.name}
            online={online}
            size="sm"
            showHeartBadge
            fallback={
              <span
                className="flex-none w-11 h-11 rounded-[13px] bg-surface-subtle text-text-primary grid place-items-center w-9 h-9 rounded-[11px]"
                aria-hidden="true"
              >
                <PoiSymbolIcon symbol={visual.symbol} size={18} />
              </span>
            }
          />
          <span className="flex-1 min-w-0 flex flex-col gap-0.75 pt-0.25">
            <strong className="text-[0.96875rem] leading-[1.25] [font-weight:660] [letter-spacing:-0.025em] text-text-primary [overflow-wrap:anywhere]">
              {item.location.name}
            </strong>
            <span className="text-[0.8125rem] leading-[1.35] text-text-secondary [overflow-wrap:anywhere]">
              {subtitle}
            </span>
            {item.notes && (
              <span className="text-[0.84375rem] leading-[1.4] text-text-primary [opacity:0.86] [overflow-wrap:anywhere]">
                {item.notes}
              </span>
            )}
            {!activeCollection && placeCollections.length > 0 && (
              <span className="mt-[var(--spacing,0.25rem)] inline-flex flex-wrap items-center gap-1.5">
                {placeCollections.map((col) => (
                  <span key={col.id} className="inline-flex items-center gap-1 px-2 py-0.5 rounded-pill bg-surface-subtle text-text-secondary text-[0.75rem] font-[560]">
                    <FolderIcon size={11} />
                    <span>{col.name}</span>
                  </span>
                ))}
              </span>
            )}
          </span>
        </button>

        <div className="flex flex-wrap items-center gap-1.5 pl-12 [.saved-split-row--has-photo_&]:pl-17">
          {plannedMatches.map((match) => (
            <button
              key={match.stop.id}
              type="button"
              className={`${savedPlaceInlinePlannedClass} tabular-nums`}
              onClick={() => onViewStopInItinerary(match.stop)}
            >
              <CheckIcon size={14} />
              <span>{formatPlannedVisitChip(match)}</span>
            </button>
          ))}

          {canEdit &&
            plannedMatches.length === 0 &&
            suggestedMatches.slice(0, 1).map((match) => (
              <button
                key={match.stop.id}
                type="button"
                className={savedPlaceSuggestPillClass}
                disabled={busy || !online}
                onClick={() => handleLinkSuggestedStop(item, match)}
              >
                <LinkIcon size={12} />
                <span>Link to {formatPlannedVisitChip(match)}</span>
              </button>
            ))}

          {canEdit && (
            <SavedPlaceDayPicker
              place={item}
              days={days}
              plannedMatches={plannedMatches}
              busy={busy}
              online={online}
              variant="inline"
              align="left"
              buttonLabel={
                plannedMatches.length > 0 ? "Visit again" : "Add to day"
              }
              onAddToDay={(target, dayDate) =>
                handleAddSavedPlaceToDay(target, dayDate, false)
              }
              onRequestCustomDay={(target) => {
                setTargetDay(days[0]?.date ?? defaultDay);
                setCopyNoteOnAdd(false);
                setAddingSaved(target);
              }}
            />
          )}
        </div>
      </div>

      <SavedPlaceActionsMenu
        place={item}
        plannedMatches={plannedMatches}
        activeCollection={activeCollection}
        directionsUrl={directionsUrl}
        canEdit={canEdit}
        busy={busy}
        online={online}
        showMapAction={!mapOpen}
        onShowOnMap={(target) => selectPin(`saved:${target.id}`)}
        onViewInItinerary={() => {
          if (plannedMatches[0]) onViewStopInItinerary(plannedMatches[0].stop);
        }}
        onAddToDayModal={(target) => {
          setTargetDay(days[0]?.date ?? defaultDay);
          setCopyNoteOnAdd(false);
          setAddingSaved(target);
        }}
        onManageCollections={(target) => setCollectionsForPlace(target)}
        onRemoveFromCollection={handleRemoveFromCollection}
        onEdit={(target) => {
          setEditorMessage("");
          setEdit({
            point: [target.location.longitude, target.location.latitude],
            place: target,
            revision: snapshot.trip.revision,
          });
        }}
        onDelete={(target) =>
          setDeleting({ place: target, revision: snapshot.trip.revision })
        }
      />
    </li>
  );
}
