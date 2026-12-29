import { useId, useState, type FormEvent } from "react";
import { isApiError, isStaleRevisionError } from "../../api/client";
import type {
  DayOrigin,
  Location,
  MapsConfig,
  PinnedLocation,
  SavedPlace,
  TripSnapshot,
} from "../../api/types";
import { useAuth } from "../../lib/auth";
import { formatLocalDateLong } from "../../lib/dates";
import type { ResolvedDayOrigin } from "../../lib/dayOrigin";
import type { Coordinates } from "../../lib/maps";
import type { ResolvedTripSearchScope } from "../../lib/searchScope";
import { AlertIcon, BedIcon, MapPinIcon, RefreshIcon } from "../Icons";
import { LocationSearch } from "../maps/LocationSearch";
import { Modal } from "../Modal";
import {
  bookingCheckClass,
} from "./bookingCheckClasses";
import {
  btnClass,
  conflictCardClass,
  conflictCardCopyClass,
  conflictCardHeaderClass,
  conflictCardTitleClass,
  dialogActionsClass,
  fieldClass,
  fieldHintClass,
  fieldLabelClass,
  formStackClass,
  inlineBannerClass,
  inputClass,
} from "../uiClasses";

export interface DayOriginModalProps {
  snapshot: TripSnapshot;
  dayDate: string;
  resolved: ResolvedDayOrigin;
  savedPlaces: SavedPlace[];
  mapsConfig?: MapsConfig;
  searchBias?: Coordinates | null;
  searchScope?: ResolvedTripSearchScope;
  onClose: () => void;
  onSaved: (snapshot: TripSnapshot) => void;
  onReloadLatest: () => Promise<TripSnapshot | null>;
}

type OriginChoice = "auto" | "stay" | "custom" | "none";

export function DayOriginModal({
  snapshot,
  dayDate,
  resolved,
  savedPlaces,
  mapsConfig,
  searchBias,
  searchScope,
  onClose,
  onSaved,
  onReloadLatest,
}: DayOriginModalProps) {
  const { api } = useAuth();
  const formId = useId();
  const stays = snapshot.stays ?? [];
  const existing = snapshot.days.find((d) => d.date === dayDate)?.origin ?? null;

  const [baseRevision, setBaseRevision] = useState(snapshot.trip.revision);
  const [choice, setChoice] = useState<OriginChoice>(() => {
    if (!existing) return "auto";
    return existing.mode;
  });
  const [stayId, setStayId] = useState<string>(
    existing?.stayId ?? resolved.stay?.id ?? stays[0]?.id ?? "",
  );
  const [customLocation, setCustomLocation] = useState<Location | null>(
    existing?.mode === "custom" ? (existing.location ?? null) : null,
  );
  const [error, setError] = useState<string | null>(null);
  const [conflictRev, setConflictRev] = useState<number | null>(null);
  const [saving, setSaving] = useState(false);
  const [reloading, setReloading] = useState(false);

  const handleReload = async () => {
    setReloading(true);
    setError(null);
    try {
      const fresh = await onReloadLatest();
      if (fresh) {
        setBaseRevision(fresh.trip.revision);
        setConflictRev(null);
      }
    } catch (err) {
      setError(isApiError(err) ? err.message : "Could not reload the latest trip.");
    } finally {
      setReloading(false);
    }
  };

  const handleSubmit = async (event: FormEvent) => {
    event.preventDefault();
    if (saving || conflictRev !== null) return;
    setError(null);

    let origin: DayOrigin | null = null;
    if (choice === "stay") {
      if (!stayId) {
        setError("Choose a stay for this morning.");
        return;
      }
      origin = { mode: "stay", stayId };
    } else if (choice === "custom") {
      if (!customLocation?.name.trim()) {
        setError("Choose or type a custom starting location.");
        return;
      }
      origin = { mode: "custom", location: customLocation };
    } else if (choice === "none") {
      origin = { mode: "none" };
    }

    setSaving(true);
    try {
      const updated = await api.updateDayOrigin(snapshot.trip.id, dayDate, {
        expectedRevision: baseRevision,
        origin,
      });
      onSaved(updated);
      onClose();
    } catch (err) {
      if (isStaleRevisionError(err)) {
        setConflictRev(err.currentRevision ?? baseRevision + 1);
      } else {
        setError(isApiError(err) ? err.message : "Could not update day starting point.");
      }
    } finally {
      setSaving(false);
    }
  };

  return (
    <Modal
      title="Change starting point"
      subtitle={formatLocalDateLong(dayDate)}
      size="compact"
      onClose={() => {
        if (!saving) onClose();
      }}
      footer={
        <div className={dialogActionsClass}>
          <button type="button" className={btnClass("secondary")} onClick={onClose} disabled={saving}>
            Cancel
          </button>
          <button
            type="submit"
            form={formId}
            className={btnClass("primary")}
            disabled={saving || conflictRev !== null}
          >
            {saving ? "Saving..." : "Save starting point"}
          </button>
        </div>
      }
    >
      <form id={formId} className={formStackClass} onSubmit={(e) => void handleSubmit(e)}>
        {conflictRev !== null && (
          <div className={conflictCardClass} role="alert">
            <div className={conflictCardHeaderClass}>
              <AlertIcon size={18} />
              <div>
                <h3 className={conflictCardTitleClass}>Itinerary changed elsewhere</h3>
                <p className={conflictCardCopyClass}>Reload revision {conflictRev} to save safely.</p>
              </div>
            </div>
            <button
              type="button"
              className={btnClass("primary", { compact: true })}
              disabled={reloading}
              onClick={() => void handleReload()}
            >
              <RefreshIcon size={15} />
              <span>{reloading ? "Reloading..." : "Reload latest"}</span>
            </button>
          </div>
        )}

        {error && (
          <div className={inlineBannerClass("error")} role="alert">
            <AlertIcon size={18} />
            <span>{error}</span>
          </div>
        )}

        <div className={formStackClass} role="radiogroup" aria-label="Starting point mode">
          <label className={bookingCheckClass}>
            <input
              type="radio"
              name="day-origin-choice"
              checked={choice === "auto"}
              onChange={() => setChoice("auto")}
            />
            <span className="flex flex-col gap-0.5 min-w-0 flex-1">
              <span className="text-[0.9375rem] font-semibold text-text-primary">Automatic default</span>
              <span className="text-[0.8125rem] text-text-secondary">
                Uses your overnight stay or overnight arrival for this day.
              </span>
            </span>
          </label>

          {stays.length > 0 && (
            <label className={bookingCheckClass}>
              <input
                type="radio"
                name="day-origin-choice"
                checked={choice === "stay"}
                onChange={() => setChoice("stay")}
              />
              <span className="flex flex-col gap-0.5 min-w-0 flex-1">
                <span className="text-[0.9375rem] font-semibold text-text-primary">Choose a stay</span>
                <span className="text-[0.8125rem] text-text-secondary">
                  Pick a specific property (helpful when stays overlap).
                </span>
              </span>
            </label>
          )}

          {choice === "stay" && stays.length > 0 && (
            <div className={fieldClass} style={{ paddingLeft: 24 }}>
              <label htmlFor={`${formId}-stay`} className={fieldLabelClass}>
                Stay
              </label>
              <select
                id={`${formId}-stay`}
                className={inputClass()}
                value={stayId}
                onChange={(e) => setStayId(e.target.value)}
              >
                {stays.map((stay) => {
                  const isActive = resolved.overlappingStays.some((s) => s.id === stay.id);
                  return (
                    <option key={stay.id} value={stay.id}>
                      {stay.title}
                      {isActive ? " (active overnight)" : ""}
                      {stay.tentative ? " · Tentative" : ""}
                    </option>
                  );
                })}
              </select>
            </div>
          )}

          <label className={bookingCheckClass}>
            <input
              type="radio"
              name="day-origin-choice"
              checked={choice === "custom"}
              onChange={() => setChoice("custom")}
            />
            <span className="flex flex-col gap-0.5 min-w-0 flex-1">
              <span className="text-[0.9375rem] font-semibold text-text-primary">Custom starting location</span>
              <span className="text-[0.8125rem] text-text-secondary">Start from a different place on this day.</span>
            </span>
          </label>

          {choice === "custom" && (
            <div className={fieldClass} style={{ paddingLeft: 24 }}>
              <label htmlFor={`${formId}-custom-loc`} className={fieldLabelClass}>
                <span style={{ display: "inline-flex", alignItems: "center", gap: 6 }}>
                  <MapPinIcon size={14} />
                  <span>Location</span>
                </span>
              </label>
              <LocationSearch
                api={api}
                capabilities={mapsConfig?.capabilities}
                savedPlaces={savedPlaces}
                bias={searchBias}
                scope={searchScope}
                allowCustomInput
                hideLabel
                label="Starting location"
                value={customLocation?.name ?? ""}
                onValueChange={(text) => setCustomLocation(text.trim() ? { name: text } : null)}
                onSelectSaved={(savedId) => {
                  const found = savedPlaces.find((p) => p.id === savedId);
                  if (found) setCustomLocation(found.location);
                }}
                onSelect={(place: PinnedLocation) =>
                  setCustomLocation({
                    name: place.name,
                    address: place.address ?? null,
                    latitude: place.latitude ?? null,
                    longitude: place.longitude ?? null,
                    ...(place.metadata ? { metadata: place.metadata } : {}),
                  })
                }
                placeholder="Search address or place..."
              />
            </div>
          )}

          <label className={bookingCheckClass}>
            <input
              type="radio"
              name="day-origin-choice"
              checked={choice === "none"}
              onChange={() => setChoice("none")}
            />
            <span className="flex flex-col gap-0.5 min-w-0 flex-1">
              <span className="text-[0.9375rem] font-semibold text-text-primary">No starting point</span>
              <span className="text-[0.8125rem] text-text-secondary">
                Hide the morning starting row on this day.
              </span>
            </span>
          </label>
        </div>

        {resolved.overlappingStays.length > 1 && (
          <p className={fieldHintClass}>
            <BedIcon size={14} style={{ verticalAlign: "middle", marginRight: 4 }} />
            {resolved.overlappingStays.length} stays cover the night before this day.
          </p>
        )}
      </form>
    </Modal>
  );
}
