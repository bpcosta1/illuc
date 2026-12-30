import { ChoiceField, MomentField } from "../Pickers";
import { useId, useState } from "react";
import type { IllucApiClient } from "../../api/client";
import type { PinnedLocation, SavedPlace } from "../../api/types";
import { formatLocalDateLong } from "../../lib/dates";
import { mapError, useMapRequest, type Coordinates } from "../../lib/maps";
import { Modal } from "../Modal";
import { Attribution } from "./Attribution";
import {
  btnClass,
  btnLinkClass,
  fieldClass,
  fieldErrorClass,
  fieldGrid2Class,
  fieldHintClass,
  fieldLabelClass,
  formStackClass,
  inputClass,
  textareaClass,
} from "../uiClasses";

interface PlaceEditorProps {
  api: IllucApiClient;
  point: Coordinates | null;
  place?: SavedPlace;
  initial?: PinnedLocation;
  days: string[];
  defaultDay: string;
  savedPlaces?: boolean;
  reverseGeocoding?: boolean;
  busy: boolean;
  online: boolean;
  feedback?: React.ReactNode;
  onClose: () => void;
  onAdd?: (location: PinnedLocation, dayDate: string) => void;
  onSave?: (location: PinnedLocation, notes?: string) => Promise<boolean>;
}

export function PlaceEditor({
  api, point, place, initial, days, defaultDay, savedPlaces, reverseGeocoding, busy, online, feedback, onClose, onAdd, onSave,
}: PlaceEditorProps) {
  const id = useId();
  const request = useMapRequest();
  const location = place?.location ?? initial;
  const [name, setName] = useState(location?.name ?? "");
  const [address, setAddress] = useState(location?.address ?? "");
  const [longitude, setLongitude] = useState(point ? String(point[0]) : "");
  const [latitude, setLatitude] = useState(point ? String(point[1]) : "");
  const [notes, setNotes] = useState(place?.notes ?? "");
  const [metadata, setMetadata] = useState(location?.metadata);
  const [day, setDay] = useState(defaultDay);
  const [status, setStatus] = useState("");
  const [lookingUp, setLookingUp] = useState(false);
  const validPoint = Boolean(latitude.trim() && longitude.trim() && Math.abs(Number(latitude)) <= 90 && Math.abs(Number(longitude)) <= 180);
  const locationDraft: PinnedLocation = {
    name: name.trim(), address: address.trim() || undefined, latitude: Number(latitude), longitude: Number(longitude), metadata,
  };

  function updateCoordinate(set: (value: string) => void, value: string) {
    request.cancel();
    setLookingUp(false);
    setStatus("");
    setMetadata(undefined);
    set(value);
  }

  function lookupAddress() {
    setStatus("Looking up address…");
    setLookingUp(true);
    void request.run(
      (signal) => api.reverseMapLocation({ latitude: Number(latitude), longitude: Number(longitude), limit: 1 }, signal),
      ({ results }) => {
        const match = results[0];
        if (match) {
          setName((current) => current.trim() ? current : match.name);
          setAddress(match.address ?? match.name);
          setMetadata(match.metadata);
        }
        setStatus(match ? "Address added. You can edit it below." : "No address found at these coordinates.");
        setLookingUp(false);
      },
      (error) => { setStatus(mapError(error)); setLookingUp(false); },
    );
  }

  return (
    <Modal title={place ? "Edit saved place" : "Name this pin"} onClose={() => { if (!busy) onClose(); }}>
      <form className={formStackClass} onSubmit={(event) => {
        event.preventDefault();
        if (busy || !validPoint || !locationDraft.name) return;
        if (place) void onSave?.(locationDraft, notes.trim() || undefined);
        else onAdd?.(locationDraft, day);
      }}>
        {feedback}
        <div className={fieldClass}>
          <label className={fieldLabelClass} htmlFor={`${id}-name`}>Place name</label>
          <input id={`${id}-name`} className={inputClass()} value={name} onChange={(event) => setName(event.target.value)} maxLength={200} required />
        </div>
        <div className={fieldClass}>
          <label className={fieldLabelClass} htmlFor={`${id}-address`}>Address</label>
          <input id={`${id}-address`} className={inputClass()} value={address} onChange={(event) => setAddress(event.target.value)} maxLength={500} />
          {reverseGeocoding && (
            <button type="button" className={btnLinkClass()} disabled={!validPoint || lookingUp || !online} onClick={lookupAddress}>Look up address</button>
          )}
          {status && <p className={fieldHintClass} role="status">{status}</p>}
          <Attribution labels={metadata?.attribution} />
          {metadata?.timeZone && <p className={fieldHintClass}>Suggested time zone · {metadata.timeZone}</p>}
        </div>
        <div className={fieldGrid2Class}>
          <div className={fieldClass}>
            <label className={fieldLabelClass} htmlFor={`${id}-latitude`}>Latitude</label>
            <input id={`${id}-latitude`} className={inputClass()} inputMode="decimal" value={latitude} onChange={(event) => updateCoordinate(setLatitude, event.target.value)} required />
          </div>
          <div className={fieldClass}>
            <label className={fieldLabelClass} htmlFor={`${id}-longitude`}>Longitude</label>
            <input id={`${id}-longitude`} className={inputClass()} inputMode="decimal" value={longitude} onChange={(event) => updateCoordinate(setLongitude, event.target.value)} required />
          </div>
        </div>
        {!validPoint && <p className={fieldErrorClass}>Enter a latitude from −90 to 90 and a longitude from −180 to 180.</p>}
        {(place || savedPlaces) && (
          <div className={fieldClass}>
            <label className={fieldLabelClass} htmlFor={`${id}-notes`}>Research note</label>
            <textarea id={`${id}-notes`} className={textareaClass} value={notes} onChange={(event) => setNotes(event.target.value)} placeholder="Try the custard tart, go early to avoid the queue..." maxLength={10000} />
            <p className={fieldHintClass}>Saved place note - visible to all trip members.</p>
          </div>
        )}
        {!place && onAdd && (
          <div className={fieldClass}>
            {days.length ? (
              <ChoiceField label="Itinerary day" value={day} onChange={setDay}
                options={days.map(date => [date, formatLocalDateLong(date)])} />
            ) : (
              <>
                <label className={fieldLabelClass} htmlFor={`${id}-day`}>Itinerary day</label>
                <MomentField id={`${id}-day`} type="date" value={day} onChange={setDay} required />
              </>
            )}
          </div>
        )}
        <div className="flex items-center flex-wrap gap-2">
          {!place && onAdd && <button className={btnClass("primary", { minHeight: "min-h-10" })} type="submit" disabled={busy || !validPoint || !locationDraft.name}>Add to itinerary</button>}
          {onSave && (place || savedPlaces) && (
            <button className={btnClass(place ? "primary" : "secondary", { minHeight: "min-h-10" })} type="button"
              disabled={busy || !online || !validPoint || !locationDraft.name}
              onClick={() => void onSave(locationDraft, notes.trim() || undefined)}>
              {place ? "Save changes" : "Save place"}
            </button>
          )}
        </div>
      </form>
    </Modal>
  );
}
