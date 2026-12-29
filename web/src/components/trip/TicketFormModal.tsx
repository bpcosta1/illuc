import { useId, useMemo, useState, type ChangeEvent, type FormEvent } from "react";
import { isApiError, isStaleRevisionError, type ApiClient } from "../../api/client";
import {
  BOOKING_CATEGORIES,
  BOOKING_CATEGORY_LABELS,
  STOP_CATEGORY_LABELS,
  type BookingCategory,
  type Ticket,
  type TripMember,
  type TripSnapshot,
  type UserSummary,
  type WriteTicketRequest,
} from "../../api/types";
import {
  formatLocalDateLong,
  getBrowserTimeZone,
  formatStopSchedule,
  type TripDaySlot,
} from "../../lib/dates";
import {
  AlertIcon,
  BookingCategoryIcon,
  LockIcon,
  RefreshIcon,
  UsersIcon,
  WifiOffIcon,
} from "../Icons";
import { Modal } from "../Modal";
import {
  formatFileSize,
  formatTicketMediaLabel,
  getMemberDisplayName,
  readAndValidateTicketFile,
  uniqueStrings,
  validateHttpUrlInput,
  type TicketMediaType,
} from "./bookingsModel";
import {
  bookingCheckClass,
  bookingDisabledCheckClass,
} from "./bookingCheckClasses";
import {
  btnClass,
  categoryGridClass,
  categoryPillClass,
  dialogActionsClass,
  fieldClass,
  fieldErrorClass,
  fieldHintClass,
  fieldLabelClass,
  fieldLabelRowClass,
  formSectionClass,
  formStackClass,
  inlineBannerClass,
  inputClass,
  segmentedBtnClass,
  segmentedClass,
  subPanelClass,
  subPanelTitleClass,
} from "../uiClasses";

type TicketSourceMode = "keep" | "file" | "url";

const NEW_BOOKING_SENTINEL = "__new_booking__";

interface TicketFormModalProps {
  mode: "create" | "edit";
  api: ApiClient;
  snapshot: TripSnapshot;
  daySlots?: TripDaySlot[];
  members: TripMember[];
  currentUser: UserSummary | null;
  online: boolean;
  initialBookingId?: string;
  initialTicket?: Ticket;
  onClose: () => void;
  onSaved: (snapshot: TripSnapshot, bookingId: string) => void;
  onIntermediateSnapshot?: (snapshot: TripSnapshot) => void;
  onReloadLatest?: () => Promise<TripSnapshot | null>;
}

const ROLE_LABELS: Record<string, string> = {
  owner: "Owner",
  editor: "Editor",
  viewer: "Viewer",
};

function localDateTimeInput(value: string | null | undefined): string {
  if (!value) return "";
  const date = new Date(value);
  if (Number.isNaN(date.getTime())) return "";
  return new Date(date.getTime() - date.getTimezoneOffset() * 60_000).toISOString().slice(0, 19);
}

export function TicketFormModal({
  mode,
  api,
  snapshot,
  daySlots = [],
  members,
  currentUser,
  online,
  initialBookingId,
  initialTicket,
  onClose,
  onSaved,
  onIntermediateSnapshot,
  onReloadLatest,
}: TicketFormModalProps) {
  const formId = useId();
  const existingBookings = useMemo(() => snapshot.bookings ?? [], [snapshot.bookings]);

  const [baseRevision, setBaseRevision] = useState(snapshot.trip.revision);
  const initialTargetBookingId =
    initialTicket?.bookingId ??
    initialBookingId ??
    (existingBookings.length > 0 ? existingBookings[0]!.id : NEW_BOOKING_SENTINEL);
  const [targetBookingId, setTargetBookingId] = useState<string>(initialTargetBookingId);
  const [newBookingTitle, setNewBookingTitle] = useState("");
  const [newBookingCategory, setNewBookingCategory] = useState<BookingCategory>("activity");
  const [selectedStopIds, setSelectedStopIds] = useState<string[]>([]);
  const [eventTarget, setEventTarget] = useState<string>(() => {
    if (initialTicket?.stopId) return `stop:${initialTicket.stopId}`;
    if (initialTicket?.stayId) return `stay:${initialTicket.stayId}`;
    if (initialTicket?.transportId && initialTicket?.transportSegmentId) {
      return `segment:${initialTicket.transportId}:${initialTicket.transportSegmentId}`;
    }
    if (initialTicket?.transportId) return `transport:${initialTicket.transportId}`;
    return "";
  });
  const [validFrom, setValidFrom] = useState(() => localDateTimeInput(initialTicket?.validFrom));
  const [validUntil, setValidUntil] = useState(() => localDateTimeInput(initialTicket?.validUntil));

  const stopGroups = useMemo(() => {
    const groups: Array<{
      date: string;
      dayNumber: number | null;
      stops: TripDaySlot["stops"];
    }> = [];
    for (const slot of daySlots) {
      if (slot.stops.length > 0) {
        groups.push({ date: slot.date, dayNumber: slot.dayNumber, stops: slot.stops });
      }
    }
    if (groups.length === 0) {
      for (const day of snapshot.days) {
        if (day.stops.length > 0) {
          groups.push({ date: day.date, dayNumber: null, stops: day.stops });
        }
      }
    }
    return groups;
  }, [daySlots, snapshot.days]);

  const toggleStop = (stopId: string) => {
    setSelectedStopIds((prev) =>
      prev.includes(stopId) ? prev.filter((id) => id !== stopId) : [...prev, stopId],
    );
  };

  const handleTargetBookingChange = (nextBookingId: string) => {
    setTargetBookingId(nextBookingId);
    setSelectedStopIds([]);
    setEventTarget("");
  };

  const [label, setLabel] = useState(initialTicket?.label ?? "");
  const [sourceMode, setSourceMode] = useState<TicketSourceMode>(
    mode === "edit" ? "keep" : "file",
  );
  const [issuerUrl, setIssuerUrl] = useState(
    mode === "edit" && initialTicket?.url ? initialTicket.url : "",
  );
  const [selectedFile, setSelectedFile] = useState<{
    name: string;
    mediaType: TicketMediaType;
    contentBase64: string;
    sizeBytes: number;
  } | null>(null);
  const [fileError, setFileError] = useState<string | null>(null);
  const [readingFile, setReadingFile] = useState(false);

  const [holderIds, setHolderIds] = useState<string[]>(() => [...(initialTicket?.holderIds ?? [])]);
  const [recipientIds, setRecipientIds] = useState<string[]>(
    () => [...(initialTicket?.recipientIds ?? [])],
  );

  const [validationError, setValidationError] = useState<string | null>(null);
  const [submitError, setSubmitError] = useState<string | null>(null);
  const [staleConflict, setStaleConflict] = useState<string | null>(null);
  const [saving, setSaving] = useState(false);
  const [reloading, setReloading] = useState(false);

  const uploaderId = initialTicket?.uploaderId ?? currentUser?.id ?? null;

  const memberList = useMemo<TripMember[]>(() => {
    const byId = new Map<string, TripMember>();
    for (const member of members) {
      byId.set(member.user.id, member);
    }
    if (currentUser && !byId.has(currentUser.id)) {
      byId.set(currentUser.id, {
        user: {
          id: currentUser.id,
          username: currentUser.username,
          displayName: currentUser.displayName,
        },
        role: snapshot.trip.role ?? "editor",
        joinedAt: snapshot.trip.createdAt,
      });
    }
    return [...byId.values()].sort((a, b) => {
      if (a.user.id === uploaderId) return -1;
      if (b.user.id === uploaderId) return 1;
      return (a.user.displayName || a.user.username).localeCompare(
        b.user.displayName || b.user.username,
      );
    });
  }, [members, currentUser, snapshot.trip.role, snapshot.trip.createdAt, uploaderId]);

  const membersById = useMemo(() => {
    const map = new Map<string, TripMember>();
    for (const member of memberList) {
      map.set(member.user.id, member);
    }
    return map;
  }, [memberList]);

  const otherMembers = useMemo(
    () => memberList.filter((member) => member.user.id !== uploaderId),
    [memberList, uploaderId],
  );

  const toggleHolder = (userId: string) => {
    setHolderIds((prev) => prev.includes(userId) ? prev.filter((id) => id !== userId) : [...prev, userId]);
  };

  const toggleRecipient = (userId: string) => {
    setRecipientIds((prev) => prev.includes(userId) ? prev.filter((id) => id !== userId) : [...prev, userId]);
  };

  const handleFileChange = async (event: ChangeEvent<HTMLInputElement>) => {
    const file = event.target.files?.[0];
    setFileError(null);
    setSelectedFile(null);
    if (!file) return;

    setReadingFile(true);
    try {
      const result = await readAndValidateTicketFile(file);
      if (!result.ok) {
        setFileError(result.error);
        return;
      }
      setSelectedFile({
        name: file.name,
        mediaType: result.mediaType,
        contentBase64: result.contentBase64,
        sizeBytes: result.sizeBytes,
      });
    } finally {
      setReadingFile(false);
    }
  };

  const effectiveMediaType: TicketMediaType | null =
    sourceMode === "file"
      ? selectedFile?.mediaType ?? null
      : sourceMode === "keep"
        ? initialTicket?.mediaType ?? null
        : null;

  const isPdfTicket = effectiveMediaType === "application/pdf";

  const otherRecipientIds = useMemo(
    () => uniqueStrings(recipientIds).filter((id) => id !== uploaderId),
    [recipientIds, uploaderId],
  );

  const peopleWithAccess = useMemo(() => {
    const names: string[] = [];
    if (uploaderId) {
      const uploaderName = getMemberDisplayName(uploaderId, membersById, currentUser);
      names.push(`${uploaderName} (you, uploader)`);
    }
    for (const id of otherRecipientIds) {
      const member = membersById.get(id);
      const name = getMemberDisplayName(id, membersById, currentUser);
      const roleSuffix = member?.role === "viewer" ? " (viewer)" : "";
      names.push(`${name}${roleSuffix}`);
    }
    return names;
  }, [uploaderId, otherRecipientIds, membersById, currentUser]);

  const revokedRecipients = useMemo(() => {
    if (mode !== "edit" || !initialTicket) return [];
    const currentSet = new Set(recipientIds);
    return initialTicket.recipientIds
      .filter((id) => id !== uploaderId && !currentSet.has(id))
      .map((id) => getMemberDisplayName(id, membersById, currentUser));
  }, [mode, initialTicket, recipientIds, uploaderId, membersById, currentUser]);

  const handleReloadLatest = async () => {
    if (!online || reloading) return;
    setReloading(true);
    setSubmitError(null);
    try {
      const latest = onReloadLatest
        ? await onReloadLatest()
        : (await api.getTripSnapshot(snapshot.trip.id)).snapshot;
      if (latest) {
        setBaseRevision(latest.trip.revision);
        setStaleConflict(null);
        onIntermediateSnapshot?.(latest);
      }
    } catch (err) {
      setSubmitError(isApiError(err) ? err.message : "Could not reload the latest trip data.");
    } finally {
      setReloading(false);
    }
  };

  const handleSubmit = async (event: FormEvent) => {
    event.preventDefault();
    if (saving || readingFile) return;

    setValidationError(null);
    setSubmitError(null);

    if (!online) {
      setSubmitError("You are offline. Reconnect before uploading or updating tickets.");
      return;
    }

    const creatingNewBooking =
      mode === "create" && targetBookingId === NEW_BOOKING_SENTINEL;
    const trimmedNewBookingTitle = newBookingTitle.trim();
    if (creatingNewBooking && !trimmedNewBookingTitle) {
      setValidationError("Enter a title for the new booking.");
      return;
    }

    const trimmedLabel = label.trim() || (creatingNewBooking ? trimmedNewBookingTitle : "");
    if (!trimmedLabel) {
      setValidationError("Ticket label is required (for example Admission or Boarding pass).");
      return;
    }

    let filePayload: Pick<WriteTicketRequest, "url" | "mediaType" | "contentBase64"> = {};
    if (sourceMode === "file") {
      if (fileError) {
        setValidationError(fileError);
        return;
      }
      if (!selectedFile) {
        setValidationError("Choose a PDF, JPEG, or PNG file to upload.");
        return;
      }
      filePayload = {
        mediaType: selectedFile.mediaType,
        contentBase64: selectedFile.contentBase64,
      };
    } else if (sourceMode === "url") {
      const parsed = validateHttpUrlInput(issuerUrl);
      if (!parsed.ok || !parsed.value) {
        setValidationError(
          !parsed.ok ? parsed.error : "Enter an http:// or https:// issuer ticket link.",
        );
        return;
      }
      filePayload = { url: parsed.value };
    }

    const fromMs = validFrom ? Date.parse(validFrom) : null;
    const untilMs = validUntil ? Date.parse(validUntil) : null;
    if ((fromMs !== null && Number.isNaN(fromMs)) || (untilMs !== null && Number.isNaN(untilMs))) {
      setValidationError("Enter valid local dates and times for the validity window.");
      return;
    }
    if (fromMs !== null && untilMs !== null && untilMs <= fromMs) {
      setValidationError("Valid until must be later than valid from.");
      return;
    }

    setSaving(true);
    try {
      const resolvedBookingId = targetBookingId;
      const filterActiveMembers = (ids: string[]) =>
        members.length > 0 ? ids.filter((id) => membersById.has(id)) : ids;

      const parsedRelevance = (() => {
        if (eventTarget.startsWith("stop:")) {
          return { stopId: eventTarget.slice(5), stayId: null, transportId: null, transportSegmentId: null };
        }
        if (eventTarget.startsWith("stay:")) {
          return { stopId: null, stayId: eventTarget.slice(5), transportId: null, transportSegmentId: null };
        }
        if (eventTarget.startsWith("segment:")) {
          const [, tId, segId] = eventTarget.split(":");
          return { stopId: null, stayId: null, transportId: tId || null, transportSegmentId: segId || null };
        }
        if (eventTarget.startsWith("transport:")) {
          return { stopId: null, stayId: null, transportId: eventTarget.slice(10), transportSegmentId: null };
        }
        return { stopId: null, stayId: null, transportId: null, transportSegmentId: null, replaceEventLink: true };
      })();

      const payload: WriteTicketRequest = {
        expectedRevision: baseRevision,
        relevance: {
          ...parsedRelevance,
          validFrom: validFrom ? new Date(validFrom).toISOString() : null,
          validUntil: validUntil ? new Date(validUntil).toISOString() : null,
        },
        ...(creatingNewBooking ? {
          newBooking: { title: trimmedNewBookingTitle, category: newBookingCategory, stopIds: uniqueStrings(selectedStopIds) },
        } : {}),
        label: trimmedLabel,
        holderIds: uniqueStrings(holderIds),
        recipientIds: uniqueStrings(filterActiveMembers(recipientIds)),
        ...filePayload,
      };

      const updated =
        mode === "edit" && initialTicket
          ? await api.updateTicket(snapshot.trip.id, initialTicket.id, payload)
          : await api.createTicket(snapshot.trip.id, creatingNewBooking ? null : resolvedBookingId, payload);

      const bookingId = creatingNewBooking
        ? updated.bookings?.find((item) => !existingBookings.some((booking) => booking.id === item.id))?.id
        : resolvedBookingId;
      onSaved(updated, bookingId ?? "");
      onClose();
    } catch (err) {
      if (isStaleRevisionError(err)) {
        setStaleConflict(
          "This trip changed elsewhere. Reload the latest version to save this ticket.",
        );
      } else {
        setSubmitError(isApiError(err) ? err.message : "Could not save this ticket.");
      }
    } finally {
      setSaving(false);
    }
  };

  const canChooseBooking = mode === "create" && !initialBookingId;
  const isCreatingNewBooking =
    mode === "create" && targetBookingId === NEW_BOOKING_SENTINEL;

  return (
    <Modal
      title={mode === "edit" ? "Manage or replace ticket" : "Add ticket"}
      subtitle={
        mode === "edit"
          ? "Update who holds or can open this ticket, or replace the original file or issuer link."
          : "Attach an original PDF, JPEG, or PNG file or save an issuer app link."
      }
      onClose={saving ? () => undefined : onClose}
      size="wide"
      footer={
        <div className={dialogActionsClass}>
          <button type="button" className={btnClass("secondary")} onClick={onClose} disabled={saving}>
            Cancel
          </button>
          <button
            type="submit"
            form={formId}
            className={btnClass("primary")}
            disabled={saving || readingFile || !online}
          >
            {saving
              ? "Saving..."
              : mode === "edit"
                ? sourceMode === "keep"
                  ? "Save ticket"
                  : "Replace ticket"
                : "Add ticket"}
          </button>
        </div>
      }
    >
      <form id={formId} className={formStackClass} onSubmit={(e) => void handleSubmit(e)} noValidate>
        {!online && (
          <div className={inlineBannerClass()} role="status">
            <WifiOffIcon size={18} />
            <span>You are offline. Reconnect to upload or update tickets.</span>
          </div>
        )}

        {staleConflict && (
          <div className={inlineBannerClass("error")} role="alert">
            <AlertIcon size={18} />
            <span style={{ flex: 1 }}>{staleConflict}</span>
            <button
              type="button"
              className={btnClass("secondary", { compact: true })}
              onClick={() => void handleReloadLatest()}
              disabled={reloading || !online}
            >
              <RefreshIcon size={15} />
              <span>{reloading ? "Reloading..." : "Reload latest"}</span>
            </button>
          </div>
        )}

        {(validationError || submitError) && (
          <div className={inlineBannerClass("error")} role="alert">
            <AlertIcon size={18} />
            <span>{validationError ?? submitError}</span>
          </div>
        )}

        {canChooseBooking && (
          <div className={fieldClass}>
            <label htmlFor={`${formId}-booking`} className={fieldLabelClass}>
              Booking
            </label>
            <select
              id={`${formId}-booking`}
              className={inputClass()}
              value={targetBookingId}
              onChange={(e) => handleTargetBookingChange(e.target.value)}
            >
              {existingBookings.map((item) => (
                <option key={item.id} value={item.id}>
                  {item.title}
                  {item.referenceCode ? ` (${item.referenceCode})` : ""}
                </option>
              ))}
              <option value={NEW_BOOKING_SENTINEL}>Create a new booking...</option>
            </select>
          </div>
        )}

        {isCreatingNewBooking && (
          <div className={subPanelClass}>
            <p className={subPanelTitleClass}>New booking details</p>
            <div className={fieldClass}>
              <label htmlFor={`${formId}-new-booking-title`} className={fieldLabelClass}>
                Booking title
              </label>
              <input
                id={`${formId}-new-booking-title`}
                data-initial-focus=""
                type="text"
                className={inputClass()}
                value={newBookingTitle}
                onChange={(e) => setNewBookingTitle(e.target.value)}
                placeholder="e.g. Palácio da Bolsa"
                maxLength={200}
                required
              />
            </div>
            <div className={categoryGridClass} role="radiogroup" aria-label="New booking category">
              {BOOKING_CATEGORIES.map((cat) => {
                const selected = newBookingCategory === cat;
                return (
                  <button
                    key={cat}
                    type="button"
                    role="radio"
                    aria-checked={selected}
                    className={categoryPillClass(selected)}
                    onClick={() => setNewBookingCategory(cat)}
                  >
                    <BookingCategoryIcon category={cat} size={16} />
                    <span>{BOOKING_CATEGORY_LABELS[cat]}</span>
                  </button>
                );
              })}
            </div>
          </div>
        )}

        <div className={fieldClass}>
          <label htmlFor={`${formId}-label`} className={fieldLabelClass}>
            Ticket label
          </label>
          <input
            id={`${formId}-label`}
            data-initial-focus={isCreatingNewBooking ? undefined : ""}
            type="text"
            className={inputClass()}
            value={label}
            onChange={(e) => setLabel(e.target.value)}
            placeholder="e.g. Admission, Outbound boarding pass, Seat 14A"
            maxLength={160}
            required
          />
        </div>

        <div className={fieldClass}>
          <label htmlFor={`${formId}-event`} className={fieldLabelClass}>Segment, stay, or visit (optional)</label>
          <select id={`${formId}-event`} className="select" value={eventTarget} onChange={(e) => setEventTarget(e.target.value)}>
            <option value="">Entire booking</option>
            {(snapshot.stays ?? []).map((stay) => (
              <option key={`stay:${stay.id}`} value={`stay:${stay.id}`}>
                Stay: {stay.title}{stay.checkInDate ? ` · ${formatLocalDateLong(stay.checkInDate)}` : ""}
              </option>
            ))}
            {(snapshot.transports ?? []).flatMap((transport) => [
              <option key={`transport:${transport.id}`} value={`transport:${transport.id}`}>
                Journey: {transport.title}
              </option>,
              ...transport.segments.map((seg, idx) => (
                <option key={`segment:${transport.id}:${seg.id}`} value={`segment:${transport.id}:${seg.id}`}>
                  {transport.title} - Leg {idx + 1}
                  {seg.departureLocation?.name && seg.arrivalLocation?.name
                    ? ` (${seg.departureLocation.name} -> ${seg.arrivalLocation.name})`
                    : ""}
                </option>
              )),
            ])}
            {stopGroups.flatMap((group) => group.stops.map((stop) => (
              <option key={`stop:${stop.id}`} value={`stop:${stop.id}`}>{stop.title} · {formatLocalDateLong(group.date)}</option>
            )))}
          </select>
          <p className={fieldHintClass}>Saving also links this event to the booking.</p>
        </div>

        <div className={fieldClass}>
          <label htmlFor={`${formId}-valid-from`} className={fieldLabelClass}>Valid from (optional)</label>
          <input id={`${formId}-valid-from`} type="datetime-local" step="1" className={inputClass()} value={validFrom} onChange={(e) => setValidFrom(e.target.value)} />
        </div>
        <div className={fieldClass}>
          <label htmlFor={`${formId}-valid-until`} className={fieldLabelClass}>Valid until (optional)</label>
          <input id={`${formId}-valid-until`} type="datetime-local" step="1" className={inputClass()} value={validUntil} onChange={(e) => setValidUntil(e.target.value)} />
          <p className={fieldHintClass}>Times use {getBrowserTimeZone()}.</p>
        </div>

        {isCreatingNewBooking && (
        <fieldset className={formSectionClass}>
          <legend className={fieldLabelClass}>Associated itinerary stops (optional)</legend>
          <p className={fieldHintClass}>
            Choose the stops covered by the new booking.
          </p>
          {stopGroups.length === 0 ? (
            <p className={fieldHintClass}>
              No itinerary stops yet. You can save this ticket now and link it to a stop later.
            </p>
          ) : (
            <div className="flex flex-col gap-3 max-h-60 overflow-y-auto p-3 rounded-field border border-solid border-divider
                   bg-surface-subtle" role="group" aria-label="Associated itinerary stops">
              {stopGroups.map((group) => (
                <div key={group.date} className="flex flex-col gap-1.5">
                  <span className="text-[0.75rem] font-bold uppercase tracking-[0.04em] text-text-secondary">
                    {group.dayNumber ? `Day ${group.dayNumber} · ` : ""}
                    {formatLocalDateLong(group.date)}
                  </span>
                  {group.stops.map((stop) => {
                    const checked = selectedStopIds.includes(stop.id);
                    const schedule = formatStopSchedule(
                      stop.dayDate,
                      stop.start,
                      stop.end,
                      snapshot.trip.homeTimeZone,
                    );
                    const timeSummary = [schedule.startText, schedule.endText]
                      .filter(Boolean)
                      .join(" - ");
                    return (
                      <label key={stop.id} className={bookingCheckClass}>
                        <input
                          type="checkbox"
                          checked={checked}
                          onChange={() => toggleStop(stop.id)}
                        />
                        <span className="flex flex-col gap-0.5 min-w-0 flex-1">
                          <span className="text-[0.9375rem] font-semibold text-text-primary">{stop.title}</span>
                          <span className="text-[0.8125rem] text-text-secondary tabular-nums">
                            {STOP_CATEGORY_LABELS[stop.category]}
                            {timeSummary ? ` · ${timeSummary}` : ""}
                          </span>
                        </span>
                      </label>
                    );
                  })}
                </div>
              ))}
            </div>
          )}
        </fieldset>

        )}

        <fieldset className={formSectionClass}>
          <legend className={fieldLabelClass}>
            {mode === "edit" ? "Ticket file or issuer link" : "Ticket source"}
          </legend>

          <div
            className={segmentedClass}
            style={{
              gridTemplateColumns: mode === "edit" ? "repeat(3, minmax(0, 1fr))" : "1fr 1fr",
            }}
            role="radiogroup"
            aria-label="Ticket source"
          >
            {mode === "edit" && (
              <button
                type="button"
                role="radio"
                aria-checked={sourceMode === "keep"}
                className={segmentedBtnClass(sourceMode === "keep")}
                onClick={() => setSourceMode("keep")}
              >
                Keep current
              </button>
            )}
            <button
              type="button"
              role="radio"
              aria-checked={sourceMode === "file"}
              className={segmentedBtnClass(sourceMode === "file")}
              onClick={() => setSourceMode("file")}
            >
              {mode === "edit" ? "Replace file" : "Original file"}
            </button>
            <button
              type="button"
              role="radio"
              aria-checked={sourceMode === "url"}
              className={segmentedBtnClass(sourceMode === "url")}
              onClick={() => setSourceMode("url")}
            >
              {mode === "edit" ? "Replace with link" : "Issuer link"}
            </button>
          </div>

          {sourceMode === "keep" && initialTicket && (
            <p className={fieldHintClass}>
              Retaining current {formatTicketMediaLabel(initialTicket)}
              {initialTicket.sizeBytes ? ` (${formatFileSize(initialTicket.sizeBytes)})` : ""}.
            </p>
          )}

          {sourceMode === "file" && (
            <div className="flex flex-col gap-2 p-4 rounded-field border border-dashed border-divider bg-surface-subtle">
              <label htmlFor={`${formId}-file`} className={fieldLabelClass}>
                Choose original file (PDF, JPEG, or PNG, max 8 MiB)
              </label>
              <input
                id={`${formId}-file`}
                type="file"
                className="text-[0.875rem] text-text-primary"
                accept="application/pdf,image/jpeg,image/png,.pdf,.jpg,.jpeg,.png"
                onChange={(e) => void handleFileChange(e)}
              />
              {readingFile && <p className={fieldHintClass}>Checking file...</p>}
              {selectedFile && (
                <p className={`${fieldHintClass} tabular-nums`}>
                  Ready: <strong>{selectedFile.name}</strong> ({selectedFile.mediaType} ·{" "}
                  {formatFileSize(selectedFile.sizeBytes)})
                </p>
              )}
              {fileError && (
                <p className={fieldErrorClass} role="alert">
                  {fileError}
                </p>
              )}
            </div>
          )}

          {sourceMode === "url" && (
            <div className={fieldClass}>
              <label htmlFor={`${formId}-issuer-url`} className={fieldLabelClass}>
                Issuer ticket URL
              </label>
              <input
                id={`${formId}-issuer-url`}
                type="url"
                className={inputClass()}
                value={issuerUrl}
                onChange={(e) => setIssuerUrl(e.target.value)}
                placeholder="https://airline.example/pass/..."
              />
              <p className={fieldHintClass}>
                Recommended for passes with rotating barcodes or airline wallet apps. Restricted to
                your selected recipients.
              </p>
            </div>
          )}
        </fieldset>

        <fieldset className={formSectionClass}>
          <legend className={fieldLabelClass}>
            <span style={{ display: "inline-flex", alignItems: "center", gap: 6 }}>
              <UsersIcon size={16} />
              <span>Ticket holder(s)</span>
            </span>
          </legend>
          <p className={fieldHintClass}>
            Assigning a holder helps travelers find their ticket. It does not transfer ownership
            with the issuer.
          </p>
          <div className="flex flex-col gap-2" role="group" aria-label="Ticket holders">
            {memberList.map((member) => {
              const id = member.user.id;
              const name = member.user.displayName?.trim() || member.user.username;
              const isSelf = id === uploaderId;
              return (
                <label key={`holder-${id}`} className={bookingCheckClass}>
                  <input
                    type="checkbox"
                    checked={holderIds.includes(id)}
                    onChange={() => toggleHolder(id)}
                  />
                  <span className="flex flex-col gap-0.5 min-w-0 flex-1">
                    <span className="text-[0.9375rem] font-semibold text-text-primary">
                      {name}
                      {isSelf ? " (you)" : ""}
                    </span>
                    <span className="text-[0.8125rem] text-text-secondary">
                      {ROLE_LABELS[member.role] ?? member.role}
                    </span>
                  </span>
                </label>
              );
            })}
          </div>
        </fieldset>

        <fieldset className={formSectionClass}>
          <div className={fieldLabelRowClass}>
            <legend className={fieldLabelClass}>
              <span style={{ display: "inline-flex", alignItems: "center", gap: 6 }}>
                <LockIcon size={16} />
                <span>Who can open this ticket</span>
              </span>
            </legend>
          </div>
          <p className={fieldHintClass}>
            Private by default. Only you and the people checked below can open this file or link
            (viewers can be granted read access).
          </p>

          <div className="flex flex-col gap-2" role="group" aria-label="Ticket recipients">
            {uploaderId && (
              <label className={bookingDisabledCheckClass}>
                <input type="checkbox" checked disabled readOnly />
                <span className="flex flex-col gap-0.5 min-w-0 flex-1">
                  <span className="text-[0.9375rem] font-semibold text-text-primary">
                    {getMemberDisplayName(uploaderId, membersById, currentUser)} (you)
                  </span>
                  <span className="text-[0.8125rem] text-text-secondary">Uploader - always has access</span>
                </span>
              </label>
            )}

            {otherMembers.map((member) => {
              const id = member.user.id;
              const name = member.user.displayName?.trim() || member.user.username;
              const isHolder = holderIds.includes(id);
              return (
                <label key={`recipient-${id}`} className={bookingCheckClass}>
                  <input
                    type="checkbox"
                    checked={recipientIds.includes(id)}
                    onChange={() => toggleRecipient(id)}
                  />
                  <span className="flex flex-col gap-0.5 min-w-0 flex-1">
                    <span className="text-[0.9375rem] font-semibold text-text-primary">{name}</span>
                    <span className="text-[0.8125rem] text-text-secondary">
                      {ROLE_LABELS[member.role] ?? member.role}
                      {isHolder ? " · Assigned holder" : ""}
                    </span>
                  </span>
                </label>
              );
            })}
          </div>
        </fieldset>

        <div className="flex flex-col gap-2 p-4 rounded-field border border-solid border-divider bg-surface-subtle
               text-[0.875rem] leading-[1.45]" role="region" aria-label="Sharing summary">
          <span className="inline-flex items-center gap-1.5 font-bold text-text-primary">
            <LockIcon size={15} />
            <span>
              {otherRecipientIds.length === 0
                ? "Private to you"
                : `Shared with ${otherRecipientIds.length} ${otherRecipientIds.length === 1 ? "other traveler" : "other travelers"}`}
            </span>
          </span>
          <span>
            Can open this ticket: <strong>{peopleWithAccess.join(", ") || "Only you"}</strong>.
          </span>

          {isPdfTicket && otherRecipientIds.length > 0 && (
            <div className="flex items-start gap-2 p-3 rounded-[10px] border border-solid border-error-border bg-surface
                   text-text-primary text-[0.8125rem] leading-[1.45]" role="note">
              <AlertIcon size={16} style={{ flexShrink: 0, marginTop: 2 }} />
              <span>
                {holderIds.length > 1
                  ? "This PDF stays as one file. Everyone with access will be able to view every page, including other travelers' tickets."
                  : "Everyone selected above can open every page of this PDF file."}
              </span>
            </div>
          )}

          {revokedRecipients.length > 0 && (
            <div className="flex items-start gap-2 p-3 rounded-[10px] border border-solid border-error-border bg-surface
                   text-text-primary text-[0.8125rem] leading-[1.45]" role="note">
              <AlertIcon size={16} style={{ flexShrink: 0, marginTop: 2 }} />
              <span>
                Removing access for {revokedRecipients.join(", ")} blocks future downloads, but
                cannot recall copies already saved offline.
              </span>
            </div>
          )}
        </div>
      </form>
    </Modal>
  );
}
