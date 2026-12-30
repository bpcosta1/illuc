import type { Dispatch, SetStateAction } from "react";
import type { ApiClient } from "../../api/client";
import type {
  ItineraryStop,
  MapsConfig,
  PinnedLocation,
  SavedPlace,
} from "../../api/types";
import { isValidIanaTimeZone } from "../../lib/dates";
import type { LocationDraft, StopDraft } from "../../lib/drafts";
import { coordinates, type Coordinates } from "../../lib/maps";
import type { ResolvedTripSearchScope } from "../../lib/searchScope";
import { MapPinIcon } from "../Icons";
import { Attribution } from "../maps/Attribution";
import { LocationSearch } from "../maps/LocationSearch";
import {
  sectionClasses,
  sectionHeaderClasses,
  sectionTitleClasses,
  sectionTogglesClasses,
} from "./sectionClasses";
import {
  btnLinkClass,
  fieldClass,
  fieldErrorClass,
  fieldGrid2Class,
  fieldHintClass,
  fieldLabelClass,
  inputClass,
  subPanelClass,
  subPanelTitleClass,
} from "../uiClasses";

interface StopLocationFieldsProps {
  isTransport: boolean;
  setShowArrivalLocation: Dispatch<SetStateAction<boolean>>;
  showArrivalLocation: boolean;
  setShowCoordinates: Dispatch<SetStateAction<boolean>>;
  showCoordinates: boolean;
  api: ApiClient;
  mapsConfig: MapsConfig | undefined;
  searchScope: ResolvedTripSearchScope | undefined;
  initialStop: ItineraryStop | undefined;
  searchBias: Coordinates | null | undefined;
  savedPlaces: SavedPlace[];
  draft: StopDraft;
  handleCustomAddressChange: (
    key: "location" | "arrivalLocation",
    raw: string,
  ) => void;
  pickLocation: (
    key: "location" | "arrivalLocation",
    location: PinnedLocation,
    savedPlaceId?: string | null,
  ) => void;
  linkedSavedPlace: SavedPlace | undefined;
  setDraft: Dispatch<SetStateAction<StopDraft>>;
  errorFor: (field: string) => string | undefined;
  formId: string;
  updateLocation: (
    key: "location" | "arrivalLocation",
    patch: Partial<LocationDraft>,
  ) => void;
}

export function StopLocationFields({
  isTransport,
  setShowArrivalLocation,
  showArrivalLocation,
  setShowCoordinates,
  showCoordinates,
  api,
  mapsConfig,
  searchScope,
  initialStop,
  searchBias,
  savedPlaces,
  draft,
  handleCustomAddressChange,
  pickLocation,
  linkedSavedPlace,
  setDraft,
  errorFor,
  formId,
  updateLocation,
}: StopLocationFieldsProps) {
  const suggestZone = (
    key: "location" | "arrivalLocation",
    moment: "start" | "end",
  ) => {
    const zone = draft[key].metadata?.timeZone;
    return (
      <>
        <Attribution labels={draft[key].metadata?.attribution} />
        {zone && isValidIanaTimeZone(zone) && (
          <div className="flex flex-wrap items-baseline gap-x-2 gap-y-0.5 text-[0.8125rem] text-text-secondary">
            <span>Suggested time zone · {zone}</span>
            {draft[moment].enabled && draft[moment].timeZone !== zone && (
              <button
                type="button"
                className={btnLinkClass()}
                onClick={() =>
                  setDraft((prev) => ({
                    ...prev,
                    [moment]: { ...prev[moment], timeZone: zone },
                  }))
                }
              >
                Use time zone for {moment === "start" ? "start" : "end"}
              </button>
            )}
          </div>
        )}
      </>
    );
  };

  return (
    <>
      {/* Unified Place or address (search saved/live OR type any custom address directly) */}
      <fieldset className={sectionClasses}>
        <div className={sectionHeaderClasses}>
          <legend className={sectionTitleClasses}>
            <MapPinIcon size={17} />
            <span>
              {isTransport ? "Departure & arrival places" : "Place or address"}
            </span>
          </legend>
          <div className={sectionTogglesClasses}>
            {!isTransport && (
              <button
                type="button"
                className={btnLinkClass()}
                onClick={() => setShowArrivalLocation((v) => !v)}
              >
                {showArrivalLocation ? "Hide arrival" : "+ Arrival"}
              </button>
            )}
            <button
              type="button"
              className={btnLinkClass()}
              onClick={() => setShowCoordinates((v) => !v)}
            >
              {showCoordinates ? "Hide coords" : "+ Coords"}
            </button>
          </div>
        </div>

        <LocationSearch
          api={api}
          capabilities={mapsConfig?.capabilities}
          scope={searchScope}
          bias={
            searchScope?.defaultArea?.center ??
            coordinates(initialStop?.location) ??
            searchBias
          }
          savedPlaces={savedPlaces}
          allowCustomInput
          hideLabel
          label={
            isTransport ? "Departure place or address" : "Place or address"
          }
          placeholder={
            isTransport
              ? "Search or type departure station, airport, or address"
              : "Search or type any place or address"
          }
          value={draft.location.name}
          onValueChange={(next) => handleCustomAddressChange("location", next)}
          onSelectSaved={(savedId) => {
            const found = savedPlaces.find((item) => item.id === savedId);
            if (found) pickLocation("location", found.location, found.id);
          }}
          onSelect={(location) => pickLocation("location", location, null)}
        />
        {(draft.location.address ||
          (draft.location.latitude && draft.location.longitude)) && (
          <div
            className="flex items-center justify-between gap-2.5 rounded-[12px] border border-solid border-divider bg-surface-subtle px-3 py-2 text-[0.85rem]"
            role="status"
          >
            <div className="flex min-w-0 flex-col gap-0.5 [&_strong]:overflow-hidden [&_strong]:text-ellipsis [&_span]:overflow-hidden [&_span]:text-ellipsis [&_span]:text-text-secondary">
              <strong>{draft.location.name}</strong>
              {draft.location.address &&
                draft.location.address !== draft.location.name && (
                  <span>{draft.location.address}</span>
                )}
            </div>
            <button
              type="button"
              className={btnLinkClass()}
              onClick={() => handleCustomAddressChange("location", "")}
            >
              Clear place
            </button>
          </div>
        )}
        {linkedSavedPlace && (
          <p className={fieldHintClass}>
            Linked to saved place: {linkedSavedPlace.location.name}
          </p>
        )}
        {suggestZone("location", "start")}
        {errorFor("location") && (
          <p className={fieldErrorClass} role="alert">
            {errorFor("location")}
          </p>
        )}
        {errorFor("location.name") && (
          <p className={fieldErrorClass} role="alert">
            {errorFor("location.name")}
          </p>
        )}

        {showCoordinates && (
          <div className={fieldGrid2Class}>
            <div className={fieldClass}>
              <label htmlFor={`${formId}-loc-lat`} className={fieldLabelClass}>
                Latitude
              </label>
              <input
                id={`${formId}-loc-lat`}
                type="text"
                inputMode="decimal"
                className={inputClass({ className: "tabular-nums" })}
                value={draft.location.latitude}
                onChange={(e) =>
                  updateLocation("location", { latitude: e.target.value })
                }
                placeholder="38.7756"
              />
              {errorFor("location.latitude") && (
                <p className={fieldErrorClass} role="alert">
                  {errorFor("location.latitude")}
                </p>
              )}
            </div>
            <div className={fieldClass}>
              <label htmlFor={`${formId}-loc-lng`} className={fieldLabelClass}>
                Longitude
              </label>
              <input
                id={`${formId}-loc-lng`}
                type="text"
                inputMode="decimal"
                className={inputClass({ className: "tabular-nums" })}
                value={draft.location.longitude}
                onChange={(e) =>
                  updateLocation("location", { longitude: e.target.value })
                }
                placeholder="-9.1354"
              />
              {errorFor("location.longitude") && (
                <p className={fieldErrorClass} role="alert">
                  {errorFor("location.longitude")}
                </p>
              )}
            </div>
          </div>
        )}

        {showArrivalLocation && (
          <div className={subPanelClass}>
            <p className={subPanelTitleClass}>Arrival place</p>
            <LocationSearch
              api={api}
              capabilities={mapsConfig?.capabilities}
              scope={searchScope}
              bias={
                searchScope?.defaultArea?.center ??
                coordinates(initialStop?.arrivalLocation) ??
                searchBias
              }
              savedPlaces={savedPlaces}
              allowCustomInput
              hideLabel
              label="Arrival place or address"
              placeholder="Search or type arrival station, airport, or address"
              value={draft.arrivalLocation.name}
              onValueChange={(next) =>
                handleCustomAddressChange("arrivalLocation", next)
              }
              onSelectSaved={(savedId) => {
                const found = savedPlaces.find((item) => item.id === savedId);
                if (found) pickLocation("arrivalLocation", found.location);
              }}
              onSelect={(location) => pickLocation("arrivalLocation", location)}
            />
            {(draft.arrivalLocation.address ||
              (draft.arrivalLocation.latitude &&
                draft.arrivalLocation.longitude)) && (
              <div
                className="flex items-center justify-between gap-2.5 rounded-[12px] border border-solid border-divider bg-surface-subtle px-3 py-2 text-[0.85rem]"
                role="status"
              >
                <div className="flex min-w-0 flex-col gap-0.5 [&_strong]:overflow-hidden [&_strong]:text-ellipsis [&_span]:overflow-hidden [&_span]:text-ellipsis [&_span]:text-text-secondary">
                  <strong>{draft.arrivalLocation.name}</strong>
                  {draft.arrivalLocation.address &&
                    draft.arrivalLocation.address !==
                      draft.arrivalLocation.name && (
                      <span>{draft.arrivalLocation.address}</span>
                    )}
                </div>
                <button
                  type="button"
                  className={btnLinkClass()}
                  onClick={() =>
                    handleCustomAddressChange("arrivalLocation", "")
                  }
                >
                  Clear place
                </button>
              </div>
            )}
            {suggestZone("arrivalLocation", "end")}
            {showCoordinates && (
              <div className={fieldGrid2Class}>
                <div className={fieldClass}>
                  <label htmlFor={`${formId}-arr-lat`} className={fieldLabelClass}>
                    Arrival latitude
                  </label>
                  <input
                    id={`${formId}-arr-lat`}
                    type="text"
                    inputMode="decimal"
                    className={inputClass({ className: "tabular-nums" })}
                    value={draft.arrivalLocation.latitude}
                    onChange={(e) =>
                      updateLocation("arrivalLocation", {
                        latitude: e.target.value,
                      })
                    }
                    placeholder="35.5494"
                  />
                </div>
                <div className={fieldClass}>
                  <label htmlFor={`${formId}-arr-lng`} className={fieldLabelClass}>
                    Arrival longitude
                  </label>
                  <input
                    id={`${formId}-arr-lng`}
                    type="text"
                    inputMode="decimal"
                    className={inputClass({ className: "tabular-nums" })}
                    value={draft.arrivalLocation.longitude}
                    onChange={(e) =>
                      updateLocation("arrivalLocation", {
                        longitude: e.target.value,
                      })
                    }
                    placeholder="139.7798"
                  />
                </div>
              </div>
            )}
            {errorFor("arrivalLocation") && (
              <p className={fieldErrorClass} role="alert">
                {errorFor("arrivalLocation")}
              </p>
            )}
          </div>
        )}
      </fieldset>
    </>
  );
}
