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
      <div className="plan-dock-row">
        <span
          className="plan-dock-badge"
          data-category={placeCategoryGroup?.toLowerCase() ?? "default"}
          aria-hidden="true"
        >
          <PoiSymbolIcon symbol={activePoiVisual?.symbol} size={17} />
        </span>
        <div className="plan-dock-copy">
          <strong className="plan-inspector-title" title={place.name}>
            {place.name}
          </strong>
          <div className="plan-dock-meta" title={place.address ?? undefined}>
            {showPlaceCategoryGroup && <span>{placeCategoryGroup}</span>}
            {showPlaceCategoryGroup && placeCategoryLabel && (
              <span className="plan-dock-sep" aria-hidden="true">
                ·
              </span>
            )}
            {placeCategoryLabel && <span>{placeCategoryLabel}</span>}
            {!hasPlaceCategoryMeta &&
              (place.address ? (
                <span className="plan-dock-address">{place.address}</span>
              ) : lookingUpAddress ? (
                <span role="status">Finding address...</span>
              ) : (
                <span className="tabular">
                  {formatCoordinatesLabel(place.latitude, place.longitude)}
                </span>
              ))}
            {selectedPlacePlannedBadge && (
              <span className="plan-place-dock-planned tabular">
                <CheckIcon size={13} />
                {selectedPlacePlannedBadge}
              </span>
            )}
          </div>
          {Number.isFinite(detourMeters) && (
            <span className="plan-inspector-sub">
              {formatDistanceMeters(detourMeters)} straight-line from the
              nearest visible stop
            </span>
          )}
          {selectedSavedPlace?.notes && (
            <p className="plan-place-dock-note">{selectedSavedPlace.notes}</p>
          )}
          {hasPlaceExtra && (
            <div className="plan-dock-extra">
              {place.metadata?.timeZone && (
                <span className="plan-inspector-sub">
                  Suggested time zone · {place.metadata.timeZone}
                </span>
              )}
              <Attribution labels={inspectorCredits} />
              {showVisiblePlaceStatus && (
                <p className="field-hint" role="status">
                  {placeStatus}
                </p>
              )}
            </div>
          )}
        </div>
        <div className="plan-dock-actions plan-dock-actions--labeled">
          {selectedPlaceDirections && (
            <a
              href={selectedPlaceDirections.url}
              target="_blank"
              rel="noopener noreferrer"
              className="plan-dock-btn"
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
              className="plan-dock-btn"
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
              className="plan-dock-btn"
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
              className="plan-dock-primary"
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
            <div className="plan-dock-day-picker" ref={dayPickerRef}>
              <button
                type="button"
                className="plan-dock-primary"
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
                    className={`plan-dock-chevron ${dayMenuOpen ? "plan-dock-chevron--open" : ""}`}
                  />
                )}
              </button>
              {hasMultipleDays && dayMenuOpen && (
                <div
                  className="plan-dock-day-menu"
                  role="menu"
                  aria-label="Choose itinerary day"
                >
                  <div className="saved-day-menu-title">Add to itinerary</div>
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
                        className={`plan-dock-day-option ${isCurrent ? "plan-dock-day-option--active" : ""}`}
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
                        <span className="plan-dock-day-option-text">
                          <strong>
                            {slot.dayNumber
                              ? `Day ${slot.dayNumber}`
                              : pill.weekday}
                          </strong>
                          <span className="tabular">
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
          className="plan-dock-close"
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
