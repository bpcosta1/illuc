import type { Dispatch, RefObject, SetStateAction } from "react";
import type {
  MapsConfig,
  PinnedLocation,
  PlaceEnrichment,
  SavedPlace,
  TripSnapshot,
} from "../../../api/types";
import {
  formatLocalDateLong,
  formatLocalDatePill,
  type TripDaySlot,
} from "../../../lib/dates";
import type { PoiVisual } from "../../../lib/mapPoi";
import {
  buildDirectionsHandoff,
  formatDistanceMeters,
  useMapRequest,
} from "../../../lib/maps";
import {
  formatCoordinatesLabel,
  type PlannedPlaceMatch,
} from "../../../lib/savedPlaces";
import {
  BookmarkIcon,
  CheckIcon,
  ChevronDownIcon,
  CloseIcon,
  DirectionsIcon,
  EditIcon,
  PlusIcon,
  PoiSymbolIcon,
} from "../../Icons";
import { Attribution } from "../../maps/Attribution";
import { PlaceEnrichmentCard } from "../../maps/PlaceEnrichmentCard";
import type { TripPlanWorkspaceProps } from "../TripPlanWorkspace";
import { isGenericPlaceName } from "./placeIdentity";
import type { EditPlace } from "./types";

const planDockRowClass =
  "flex min-w-0 items-center gap-3.5 [@container_(max-width:540px)]:grid " +
  "[@container_(max-width:540px)]:grid-cols-[auto_minmax(0,1fr)_auto] [@container_(max-width:540px)]:items-center " +
  "[@container_(max-width:540px)]:gap-2.5 [.plan-inspector-card--place_&]:gap-2.5 " +
  "[@container_(min-width:460px)]:[.plan-inspector-card--place_&]:flex";

const planDockBadgeClass =
  "plan-dock-badge grid h-10 w-10 flex-none place-items-center rounded-xl text-[color:var(--dock-badge-fg)] " +
  "bg-[var(--dock-badge-bg)] [@container_(max-width:540px)]:column-start-1 [@container_(max-width:540px)]:row-start-1 " +
  "[@container_(max-width:540px)]:h-9.5 [@container_(max-width:540px)]:w-9.5 [.plan-inspector-card--place_&]:h-8.5 " +
  "[.plan-inspector-card--place_&]:w-8.5 [.plan-inspector-card--place_&]:rounded-[10px]";

const planDockCopyClass =
  "flex min-w-0 flex-1 flex-col gap-[3px] [@container_(max-width:540px)]:column-start-2 " +
  "[@container_(max-width:540px)]:row-start-1 [.plan-inspector-card--place_&]:flex-auto";

const planInspectorTitleClass =
  "plan-inspector-title overflow-hidden text-[0.96875rem] leading-[1.25] font-bold tracking-[-0.02em] text-ellipsis " +
  "whitespace-nowrap text-text-primary [@container_(max-width:540px)]:whitespace-normal " +
  "[.plan-inspector-card--place_&]:text-[0.8125rem] [.plan-inspector-card--place_&]:tracking-[-0.025em] " +
  "[.plan-inspector-card--place_&]:whitespace-normal";

const planDockMetaClass =
  "flex min-w-0 flex-wrap items-center gap-[5px] text-[0.8125rem] leading-[1.3] text-text-secondary " +
  "[.plan-inspector-card--place_&]:text-[0.6875rem]";

const planDockAddressClass =
  "max-w-60 min-w-0 overflow-hidden text-ellipsis whitespace-nowrap [@container_(max-width:540px)]:max-w-full " +
  "[@container_(max-width:540px)]:whitespace-normal";

const planDockActionsClass =
  "plan-dock-actions ml-[var(--spacing,0.25rem)] flex flex-none items-center gap-2 " +
  "[@container_(max-width:540px)]:[grid-column:1_/_-1] [@container_(max-width:540px)]:row-start-2 " +
  "[@container_(max-width:540px)]:ml-0 [.plan-inspector-card--place_&]:ml-0 [.plan-inspector-card--place_&]:gap-1.5";

const planDockBtnClass =
  "plan-dock-btn inline-flex min-h-10 items-center justify-center gap-1.5 px-[13px] py-0 border border-solid " +
  "border-divider cursor-pointer rounded-full text-[0.8125rem] font-semibold whitespace-nowrap text-text-primary " +
  "[text-decoration-line:none] bg-surface [transition:background_150ms_ease,border-color_150ms_ease] " +
  "[&:hover:not(:disabled)]:bg-surface-subtle aria-pressed:border-text-secondary aria-pressed:bg-surface-subtle";

const planDockPrimaryClass =
  "plan-dock-primary inline-flex h-9.5 items-center justify-center gap-1.5 rounded-pill px-[15px] py-0 text-on-action " +
  "bg-action border border-solid border-transparent font-sans font-semibold text-[0.84375rem] leading-[1] " +
  "cursor-pointer whitespace-nowrap " +
  "[transition:background-color_var(--transition-fast),transform_var(--transition-fast)] " +
  "[&:hover:not(:disabled)]:bg-action-hover [&:active:not(:disabled)]:bg-action-active focus-visible:outline-2 " +
  "focus-visible:outline-solid focus-visible:outline-action focus-visible:outline-offset-2 " +
  "[@container_(max-width:540px)]:[.plan-dock-actions_&]:w-full " +
  "[@container_(max-width:540px)]:[.plan-dock-actions_&]:flex-1 [.plan-inspector-card--place_&]:h-8 " +
  "[.plan-inspector-card--place_&]:px-[11px] [.plan-inspector-card--place_&]:py-0 " +
  "[.plan-inspector-card--place_&]:text-[0.75rem] [@container_(max-width:459px)]:[.plan-inspector-card--place_&]:h-10";

const planDockDayMenuClass =
  "plan-dock-day-menu absolute right-0 bottom-[calc(100%_+_8px)] max-h-60 min-w-52.5 overflow-y-auto rounded-2xl " +
  "p-1.5 z-10 flex flex-col gap-0.5 shadow-dialog bg-surface border border-solid border-divider";

const planDockDayOptionClass =
  "flex w-full items-center justify-between gap-2.5 px-2.5 py-2 border-0 cursor-pointer rounded-[10px] text-left " +
  "text-text-primary bg-transparent [transition:background-color_var(--transition-fast)] [&:hover]:bg-surface-subtle " +
  "focus-visible:outline-2 focus-visible:outline-solid focus-visible:outline-action focus-visible:-outline-offset-2";

const planDockDayOptionTextClass =
  "flex min-w-0 flex-col gap-px [&_strong]:text-[0.8125rem] [&_strong]:leading-[1.25] [&_strong]:font-[650] " +
  "[&_span]:text-[0.75rem] [&_span]:leading-[1.25] [&_span]:text-text-secondary";

const planDockCloseClass =
  "h-8.5 w-8.5 flex-none rounded-pill grid cursor-pointer place-items-center p-0 text-text-secondary bg-transparent " +
  "border-0 [transition:background-color_var(--transition-fast),color_var(--transition-fast)] " +
  "[&:hover]:text-text-primary [&:hover]:bg-surface-subtle focus-visible:outline-2 focus-visible:outline-solid " +
  "focus-visible:outline-action focus-visible:outline-offset-2 [@container_(max-width:540px)]:column-start-3 " +
  "[@container_(max-width:540px)]:row-start-1 [@container_(max-width:540px)]:self-start " +
  "[.plan-inspector-card--place_&]:h-8 [.plan-inspector-card--place_&]:w-8 " +
  "[@container_(min-width:460px)]:[.plan-inspector-card--place_&]:self-center " +
  "[@container_(max-width:459px)]:[.plan-inspector-card--place_&]:h-10 " +
  "[@container_(max-width:459px)]:[.plan-inspector-card--place_&]:w-10";

interface PlanPlaceInspectorProps {
  placeCategoryGroup:
    | "Sights"
    | "Food"
    | "Nature"
    | "Transit"
    | "Shops"
    | "Hotels"
    | undefined;
  activePoiVisual: PoiVisual | undefined;
  place: PinnedLocation;
  showPlaceCategoryGroup: boolean;
  placeCategoryLabel: string | undefined;
  hasPlaceCategoryMeta: boolean;
  lookingUpAddress: boolean;
  selectedPlacePlannedBadge: string | null;
  detourMeters: number;
  selectedSavedPlace: SavedPlace | undefined;
  hasPlaceExtra: boolean;
  inspectorCredits: string[] | undefined;
  showVisiblePlaceStatus: boolean;
  placeStatus: string;
  selectedPlaceDirections: ReturnType<typeof buildDirectionsHandoff>;
  canEdit: boolean;
  capabilities: MapsConfig["capabilities"] | undefined;
  busy: boolean;
  online: TripPlanWorkspaceProps["online"];
  handleUnsavePlaceNow: (target: SavedPlace) => void;
  handleSavePlaceNow: () => void;
  setEditorMessage: Dispatch<SetStateAction<string>>;
  setEdit: Dispatch<SetStateAction<EditPlace | undefined>>;
  snapshot: TripSnapshot;
  selectedPlacePlannedMatches: PlannedPlaceMatch[];
  setPlace: (
    location?: PinnedLocation,
    savedPlaceId?: string,
    visual?: PoiVisual,
    options?: { isDroppedPin?: boolean; clearSelection?: boolean },
  ) => void;
  onEditStop: TripPlanWorkspaceProps["onEditStop"];
  dayPickerRef: RefObject<HTMLDivElement | null>;
  hasMultipleDays: boolean;
  dayMenuOpen: boolean;
  setDayMenuPlace: Dispatch<SetStateAction<PinnedLocation | null>>;
  days: TripDaySlot[];
  handleAddSavedPlaceToDay: (
    target: SavedPlace,
    dayDate: string,
    copyNotes?: boolean,
  ) => void;
  setTargetDay: Dispatch<SetStateAction<string>>;
  defaultDay: string;
  setCopyNoteOnAdd: Dispatch<SetStateAction<boolean>>;
  setAddingSaved: Dispatch<SetStateAction<SavedPlace | undefined>>;
  request: ReturnType<typeof useMapRequest>;
  setPlaceStatus: Dispatch<SetStateAction<string>>;
  setLookingUpAddress: Dispatch<SetStateAction<boolean>>;
  onAddLocation: TripPlanWorkspaceProps["onAddLocation"];
  activeTargetDay: string;
  setLoadingPlaceDetail: Dispatch<SetStateAction<boolean>>;
  savedEnrichmentCache: Record<string, PlaceEnrichment>;
  loadingPlaceDetail: boolean;
  settledDetailIds: ReadonlySet<string>;
}

export function PlanPlaceInspector({
  placeCategoryGroup,
  activePoiVisual,
  place,
  showPlaceCategoryGroup,
  placeCategoryLabel,
  hasPlaceCategoryMeta,
  lookingUpAddress,
  selectedPlacePlannedBadge,
  detourMeters,
  selectedSavedPlace,
  hasPlaceExtra,
  inspectorCredits,
  showVisiblePlaceStatus,
  placeStatus,
  selectedPlaceDirections,
  canEdit,
  capabilities,
  busy,
  online,
  handleUnsavePlaceNow,
  handleSavePlaceNow,
  setEditorMessage,
  setEdit,
  snapshot,
  selectedPlacePlannedMatches,
  setPlace,
  onEditStop,
  dayPickerRef,
  hasMultipleDays,
  dayMenuOpen,
  setDayMenuPlace,
  days,
  handleAddSavedPlaceToDay,
  setTargetDay,
  defaultDay,
  setCopyNoteOnAdd,
  setAddingSaved,
  request,
  setPlaceStatus,
  setLookingUpAddress,
  onAddLocation,
  activeTargetDay,
  setLoadingPlaceDetail,
  savedEnrichmentCache,
  loadingPlaceDetail,
  settledDetailIds,
}: PlanPlaceInspectorProps) {
  return (
    <>
      <div className={planDockRowClass}>
        <span
          className={planDockBadgeClass}
          data-category={placeCategoryGroup?.toLowerCase() ?? "default"}
          aria-hidden="true"
        >
          <PoiSymbolIcon symbol={activePoiVisual?.symbol} size={17} />
        </span>
        <div className={planDockCopyClass}>
          <strong className={planInspectorTitleClass} title={place.name}>
            {place.name}
          </strong>
          <div className={planDockMetaClass} title={place.address ?? undefined}>
            {showPlaceCategoryGroup && <span>{placeCategoryGroup}</span>}
            {showPlaceCategoryGroup && placeCategoryLabel && (
              <span className="opacity-55 select-none" aria-hidden="true">
                ·
              </span>
            )}
            {placeCategoryLabel && <span>{placeCategoryLabel}</span>}
            {!hasPlaceCategoryMeta &&
              (place.address ? (
                <span className={planDockAddressClass}>{place.address}</span>
              ) : lookingUpAddress ? (
                <span role="status">Finding address...</span>
              ) : (
                <span className="tabular-nums">
                  {formatCoordinatesLabel(place.latitude, place.longitude)}
                </span>
              ))}
            {selectedPlacePlannedBadge && (
              <span className="inline-flex items-center gap-[var(--spacing,0.25rem)] font-semibold text-[#2d6843] [[data-resolved-theme=dark]_&]:text-[#84dfa2] tabular-nums">
                <CheckIcon size={13} />
                {selectedPlacePlannedBadge}
              </span>
            )}
          </div>
          {Number.isFinite(detourMeters) && (
            <span className="text-[0.78125rem] text-text-secondary">
              {formatDistanceMeters(detourMeters)} straight-line from the
              nearest visible stop
            </span>
          )}
          {selectedSavedPlace?.notes && (
            <p className="mx-0 mt-1 mb-0 text-[0.84375rem] leading-[1.4] text-text-primary opacity-86">{selectedSavedPlace.notes}</p>
          )}
          {hasPlaceExtra && (
            <div className="mt-0.5 flex flex-col gap-0.5 [&_.field-hint]:m-0 [&_.field-hint]:text-[0.75rem]">
              {place.metadata?.timeZone && (
                <span className="text-[0.78125rem] text-text-secondary">
                  Suggested time zone · {place.metadata.timeZone}
                </span>
              )}
              <Attribution labels={inspectorCredits} />
              {showVisiblePlaceStatus && (
                <p className="field-hint m-0 text-[0.75rem] leading-[1.42] text-text-secondary" role="status">
                  {placeStatus}
                </p>
              )}
            </div>
          )}
        </div>
        <div className={`${planDockActionsClass} flex flex-wrap items-center gap-2`}>
          {selectedPlaceDirections && (
            <a
              href={selectedPlaceDirections.url}
              target="_blank"
              rel="noopener noreferrer"
              className={planDockBtnClass}
              aria-label={selectedPlaceDirections.label}
              title={selectedPlaceDirections.label}
            >
              <DirectionsIcon size={15} />
              <span>{selectedPlaceDirections.label}</span>
            </a>
          )}
          {canEdit && (selectedSavedPlace || capabilities?.savedPlaces) && (
            <button
              type="button"
              className={planDockBtnClass}
              aria-label={selectedSavedPlace ? "Saved" : "Save place"}
              title={
                selectedSavedPlace ? "Remove from saved places" : "Save place"
              }
              aria-pressed={Boolean(selectedSavedPlace)}
              disabled={busy || !online}
              onClick={() =>
                selectedSavedPlace
                  ? handleUnsavePlaceNow(selectedSavedPlace)
                  : handleSavePlaceNow()
              }
            >
              {selectedSavedPlace ? (
                <CheckIcon size={15} />
              ) : (
                <BookmarkIcon size={15} />
              )}
              <span>{selectedSavedPlace ? "Saved" : "Save"}</span>
            </button>
          )}
          {canEdit && selectedSavedPlace && (
            <button
              type="button"
              className={planDockBtnClass}
              aria-label="Edit details"
              title="Edit saved place details"
              disabled={busy}
              onClick={() => {
                setEditorMessage("");
                setEdit({
                  point: [
                    selectedSavedPlace.location.longitude,
                    selectedSavedPlace.location.latitude,
                  ],
                  place: selectedSavedPlace,
                  revision: snapshot.trip.revision,
                });
              }}
            >
              <EditIcon size={15} />
              <span>Edit</span>
            </button>
          )}
          {canEdit && selectedPlacePlannedMatches[0] ? (
            <button
              type="button"
              className={planDockPrimaryClass}
              disabled={busy}
              onClick={() => {
                const match = selectedPlacePlannedMatches[0]!;
                setPlace(undefined);
                onEditStop(match.stop);
              }}
            >
              <EditIcon size={15} />
              <span>Edit stop</span>
            </button>
          ) : canEdit ? (
            <div className="relative inline-flex [@container_(max-width:540px)]:flex-1" ref={dayPickerRef}>
              <button
                type="button"
                className={planDockPrimaryClass}
                disabled={busy || (Boolean(selectedSavedPlace) && !online)}
                aria-haspopup={hasMultipleDays ? "menu" : undefined}
                aria-expanded={hasMultipleDays ? dayMenuOpen : undefined}
                onClick={() => {
                  if (hasMultipleDays) {
                    setDayMenuPlace((current) =>
                      current === place ? null : place,
                    );
                    return;
                  }
                  if (selectedSavedPlace) {
                    if (days.length === 1) {
                      handleAddSavedPlaceToDay(
                        selectedSavedPlace,
                        days[0]!.date,
                        false,
                      );
                    } else {
                      setTargetDay(defaultDay);
                      setCopyNoteOnAdd(false);
                      setAddingSaved(selectedSavedPlace);
                    }
                    return;
                  }
                  request.cancel();
                  setPlaceStatus("");
                  setLookingUpAddress(false);
                  onAddLocation(place, activeTargetDay);
                  setPlace(undefined);
                }}
              >
                <PlusIcon size={15} />
                <span>Add to day</span>
                {hasMultipleDays && (
                  <ChevronDownIcon
                    size={14}
                    className={`ml-px opacity-82 [transition:transform_var(--transition-fast)] ${dayMenuOpen ? "rotate-[180deg]" : ""}`}
                  />
                )}
              </button>
              {hasMultipleDays && dayMenuOpen && (
                <div
                  className={planDockDayMenuClass}
                  role="menu"
                  aria-label="Choose itinerary day"
                >
                  <div className="text-[0.9rem] font-bold text-text-primary px-2.5 pt-1.5 pb-2.5">Add to itinerary</div>
                  {days.map((slot) => {
                    const isCurrent = slot.date === activeTargetDay;
                    const alreadyPlannedOnDay =
                      selectedPlacePlannedMatches.some(
                        (match) => match.day.date === slot.date,
                      );
                    const pill = formatLocalDatePill(slot.date);
                    return (
                      <button
                        key={slot.date}
                        type="button"
                        role="menuitem"
                        className={`${planDockDayOptionClass} ${isCurrent ? "bg-selected" : ""}`}
                        onClick={() => {
                          setDayMenuPlace(null);
                          if (selectedSavedPlace) {
                            handleAddSavedPlaceToDay(
                              selectedSavedPlace,
                              slot.date,
                              false,
                            );
                            return;
                          }
                          request.cancel();
                          setPlaceStatus("");
                          setLookingUpAddress(false);
                          onAddLocation(place, slot.date);
                          setPlace(undefined);
                        }}
                      >
                        <span className={planDockDayOptionTextClass}>
                          <strong>
                            {slot.dayNumber
                              ? `Day ${slot.dayNumber}`
                              : pill.weekday}
                          </strong>
                          <span className="tabular-nums">
                            {slot.dayNumber
                              ? `${pill.weekday}, ${pill.monthDay}`
                              : formatLocalDateLong(slot.date)}
                          </span>
                        </span>
                        {(alreadyPlannedOnDay ||
                          (!selectedSavedPlace && isCurrent)) && (
                          <CheckIcon size={14} />
                        )}
                      </button>
                    );
                  })}
                </div>
              )}
            </div>
          ) : null}
        </div>
        <button
          type="button"
          className={planDockCloseClass}
          aria-label="Close details"
          title="Close details"
          onClick={() => {
            request.cancel();
            setLookingUpAddress(false);
            setLoadingPlaceDetail(false);
            setDayMenuPlace(null);
            setPlace(undefined);
          }}
        >
          <CloseIcon size={16} />
        </button>
      </div>
      <PlaceEnrichmentCard
        enrichment={
          place.metadata?.enrichment ??
          (selectedSavedPlace
            ? savedEnrichmentCache[selectedSavedPlace.id]
            : undefined)
        }
        placeName={place.name}
        online={online}
        loading={
          loadingPlaceDetail ||
          Boolean(
            selectedSavedPlace &&
              online &&
              capabilities?.placeDetails &&
              !selectedSavedPlace.location.metadata?.enrichment &&
              !savedEnrichmentCache[selectedSavedPlace.id] &&
              (selectedSavedPlace.location.metadata?.sourceId ||
                !isGenericPlaceName(selectedSavedPlace.location.name)) &&
              !settledDetailIds.has(`saved:${selectedSavedPlace.id}`),
          )
        }
      />
    </>
  );
}
