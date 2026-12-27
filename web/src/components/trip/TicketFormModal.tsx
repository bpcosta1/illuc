import { useId, useMemo, useState, type ChangeEvent, type FormEvent } from "react";
import { isApiError, isStaleRevisionError, type ApiClient } from "../../api/client";
import {
  STOP_CATEGORIES,
  STOP_CATEGORY_LABELS,
  type StopCategory,
  type Ticket,
  type TripMember,
  type TripSnapshot,
  type UserSummary,
  type WriteTicketRequest,
} from "../../api/types";
import {
  formatLocalDateLong,
  formatStopSchedule,
  type TripDaySlot,
} from "../../lib/dates";
import {
  AlertIcon,
  CategoryIcon,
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
  const [newBookingCategory, setNewBookingCategory] = useState<StopCategory>("activity");
  const [createdBookingId, setCreatedBookingId] = useState<string | null>(null);
  const [selectedStopIds, setSelectedStopIds] = useState<string[]>(() => {
    const matched = existingBookings.find((item) => item.id === initialTargetBookingId);
    return matched ? [...matched.stopIds] : [];
  });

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
    const matched = existingBookings.find((item) => item.id === nextBookingId);
    setSelectedStopIds(matched ? [...matched.stopIds] : []);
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
  const [recipientsCustomized, setRecipientsCustomized] = useState(mode === "edit");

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
    setHolderIds((prev) => {
      const next = prev.includes(userId)
        ? prev.filter((id) => id !== userId)
        : [...prev, userId];
      if (!recipientsCustomized) {
        setRecipientIds(next);
      }
      return next;
    });
  };

  const toggleRecipient = (userId: string) => {
    setRecipientsCustomized(true);
    setRecipientIds((prev) =>
      prev.includes(userId) ? prev.filter((id) => id !== userId) : [...prev, userId],
    );
  };

  const syncRecipientsToHolders = () => {
    setRecipientIds([...holderIds]);
    setRecipientsCustomized(false);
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
      mode === "create" && !createdBookingId && targetBookingId === NEW_BOOKING_SENTINEL;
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

    setSaving(true);
    try {
      let resolvedBookingId = createdBookingId ?? targetBookingId;
      let revisionToUse = baseRevision;

      if (creatingNewBooking) {
        const previousIds = new Set(existingBookings.map((item) => item.id));
        const bookingSnapshot = await api.createBooking(snapshot.trip.id, {
          expectedRevision: revisionToUse,
          title: trimmedNewBookingTitle,
          category: newBookingCategory,
          stopIds: uniqueStrings(selectedStopIds),
        });

        const newlyCreated =
          bookingSnapshot.bookings?.find((item) => !previousIds.has(item.id)) ??
          bookingSnapshot.bookings?.[bookingSnapshot.bookings.length - 1];
        if (!newlyCreated) {
          throw new Error("Booking was created, but its ID was not returned in the trip snapshot.");
        }

        resolvedBookingId = newlyCreated.id;
        revisionToUse = bookingSnapshot.trip.revision;
        setCreatedBookingId(resolvedBookingId);
        setTargetBookingId(resolvedBookingId);
        setBaseRevision(revisionToUse);
        onIntermediateSnapshot?.(bookingSnapshot);
      } else {
        const currentBooking = existingBookings.find((item) => item.id === resolvedBookingId);
        const normalizedStops = uniqueStrings(selectedStopIds);
        const existingStops = uniqueStrings(currentBooking?.stopIds ?? []);
        const stopsChanged =
          currentBooking &&
          (normalizedStops.length !== existingStops.length ||
            normalizedStops.some((id) => !existingStops.includes(id)));
        if (currentBooking && stopsChanged) {
          const updatedBookingSnapshot = await api.updateBooking(
            snapshot.trip.id,
            currentBooking.id,
            {
              expectedRevision: revisionToUse,
              title: currentBooking.title,
              category: currentBooking.category,
              stopIds: normalizedStops,
              provider: currentBooking.provider ?? null,
              referenceCode: currentBooking.referenceCode ?? null,
              url: currentBooking.url ?? null,
              notes: currentBooking.notes ?? null,
              ...(currentBooking.start ? { start: currentBooking.start } : {}),
              ...(currentBooking.end ? { end: currentBooking.end } : {}),
            },
          );
          revisionToUse = updatedBookingSnapshot.trip.revision;
          setBaseRevision(revisionToUse);
          onIntermediateSnapshot?.(updatedBookingSnapshot);
        }
      }

      const filterActiveMembers = (ids: string[]) =>
        members.length > 0 ? ids.filter((id) => membersById.has(id)) : ids;

      const payload: WriteTicketRequest = {
        expectedRevision: revisionToUse,
        label: trimmedLabel,
        holderIds: uniqueStrings(filterActiveMembers(holderIds)),
        recipientIds: uniqueStrings(filterActiveMembers(recipientIds)),
        ...filePayload,
      };

      const updated =
        mode === "edit" && initialTicket
          ? await api.updateTicket(snapshot.trip.id, initialTicket.id, payload)
          : await api.createTicket(snapshot.trip.id, resolvedBookingId, payload);

      onSaved(updated, resolvedBookingId);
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

  const canChooseBooking = mode === "create" && !initialBookingId && !createdBookingId;
  const isCreatingNewBooking =
    mode === "create" && !createdBookingId && targetBookingId === NEW_BOOKING_SENTINEL;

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
        <div className="dialog-actions">
          <button type="button" className="btn btn-secondary" onClick={onClose} disabled={saving}>
            Cancel
          </button>
          <button
            type="submit"
            form={formId}
            className="btn btn-primary"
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
      <form id={formId} className="form-stack" onSubmit={(e) => void handleSubmit(e)} noValidate>
        {!online && (
          <div className="inline-banner" role="status">
            <WifiOffIcon size={18} />
            <span>You are offline. Reconnect to upload or update tickets.</span>
          </div>
        )}

        {staleConflict && (
          <div className="inline-banner inline-banner--error" role="alert">
            <AlertIcon size={18} />
            <span style={{ flex: 1 }}>{staleConflict}</span>
            <button
              type="button"
              className="btn btn-secondary btn-compact"
              onClick={() => void handleReloadLatest()}
              disabled={reloading || !online}
            >
              <RefreshIcon size={15} />
              <span>{reloading ? "Reloading..." : "Reload latest"}</span>
            </button>
          </div>
        )}

        {(validationError || submitError) && (
          <div className="inline-banner inline-banner--error" role="alert">
            <AlertIcon size={18} />
            <span>{validationError ?? submitError}</span>
          </div>
        )}

        {canChooseBooking && (
          <div className="field">
            <label htmlFor={`${formId}-booking`} className="field-label">
              Booking
            </label>
            <select
              id={`${formId}-booking`}
              className="input"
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
          <div className="sub-panel">
            <p className="sub-panel-title">New booking details</p>
            <div className="field">
              <label htmlFor={`${formId}-new-booking-title`} className="field-label">
                Booking title
              </label>
              <input
                id={`${formId}-new-booking-title`}
                data-initial-focus=""
                type="text"
                className="input"
                value={newBookingTitle}
                onChange={(e) => setNewBookingTitle(e.target.value)}
                placeholder="e.g. Palácio da Bolsa"
                maxLength={200}
                required
              />
            </div>
            <div className="category-grid" role="radiogroup" aria-label="New booking category">
              {STOP_CATEGORIES.map((cat) => {
                const selected = newBookingCategory === cat;
                return (
                  <button
                    key={cat}
                    type="button"
                    role="radio"
                    aria-checked={selected}
                    className={`category-pill${selected ? " category-pill--selected" : ""}`}
                    onClick={() => setNewBookingCategory(cat)}
                  >
                    <CategoryIcon category={cat} size={16} />
                    <span>{STOP_CATEGORY_LABELS[cat]}</span>
                  </button>
                );
              })}
            </div>
          </div>
        )}

        <div className="field">
          <label htmlFor={`${formId}-label`} className="field-label">
            Ticket label
          </label>
          <input
            id={`${formId}-label`}
            data-initial-focus={isCreatingNewBooking ? undefined : ""}
            type="text"
            className="input"
            value={label}
            onChange={(e) => setLabel(e.target.value)}
            placeholder="e.g. Admission, Outbound boarding pass, Seat 14A"
            maxLength={160}
            required
          />
        </div>

        <fieldset className="form-section">
          <legend className="field-label">Associated itinerary stops (optional)</legend>
          <p className="field-hint">
            Link this ticket to one or more stops on your itinerary so it appears right on the stop.
          </p>
          {stopGroups.length === 0 ? (
            <p className="field-hint">
              No itinerary stops yet. You can save this ticket now and link it to a stop later.
            </p>
          ) : (
            <div className="booking-stop-picker" role="group" aria-label="Associated itinerary stops">
              {stopGroups.map((group) => (
                <div key={group.date} className="booking-stop-day-group">
                  <span className="booking-stop-day-label">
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
                      <label key={stop.id} className="booking-check-item">
                        <input
                          type="checkbox"
                          checked={checked}
                          onChange={() => toggleStop(stop.id)}
                        />
                        <span className="booking-check-copy">
                          <span className="booking-check-title">{stop.title}</span>
                          <span className="booking-check-sub tabular">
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

        <fieldset className="form-section">
          <legend className="field-label">
            {mode === "edit" ? "Ticket file or issuer link" : "Ticket source"}
          </legend>

          <div
            className="segmented"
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
                className={`segmented-btn${sourceMode === "keep" ? " segmented-btn--selected" : ""}`}
                onClick={() => setSourceMode("keep")}
              >
                Keep current
              </button>
            )}
            <button
              type="button"
              role="radio"
              aria-checked={sourceMode === "file"}
              className={`segmented-btn${sourceMode === "file" ? " segmented-btn--selected" : ""}`}
              onClick={() => setSourceMode("file")}
            >
              {mode === "edit" ? "Replace file" : "Original file"}
            </button>
            <button
              type="button"
              role="radio"
              aria-checked={sourceMode === "url"}
              className={`segmented-btn${sourceMode === "url" ? " segmented-btn--selected" : ""}`}
              onClick={() => setSourceMode("url")}
            >
              {mode === "edit" ? "Replace with link" : "Issuer link"}
            </button>
          </div>

          {sourceMode === "keep" && initialTicket && (
            <p className="field-hint">
              Retaining current {formatTicketMediaLabel(initialTicket)}
              {initialTicket.sizeBytes ? ` (${formatFileSize(initialTicket.sizeBytes)})` : ""}. Only
              label, holders, and sharing grants will change.
            </p>
          )}

          {sourceMode === "file" && (
            <div className="ticket-file-box">
              <label htmlFor={`${formId}-file`} className="field-label">
                Choose original file (PDF, JPEG, or PNG, max 8 MiB)
              </label>
              <input
                id={`${formId}-file`}
                type="file"
                className="ticket-file-input"
                accept="application/pdf,image/jpeg,image/png,.pdf,.jpg,.jpeg,.png"
                onChange={(e) => void handleFileChange(e)}
              />
              {readingFile && <p className="field-hint">Checking file...</p>}
              {selectedFile && (
                <p className="field-hint tabular">
                  Ready: <strong>{selectedFile.name}</strong> ({selectedFile.mediaType} ·{" "}
                  {formatFileSize(selectedFile.sizeBytes)})
                </p>
              )}
              {fileError && (
                <p className="field-error" role="alert">
                  {fileError}
                </p>
              )}
            </div>
          )}

          {sourceMode === "url" && (
            <div className="field">
              <label htmlFor={`${formId}-issuer-url`} className="field-label">
                Issuer ticket URL
              </label>
              <input
                id={`${formId}-issuer-url`}
                type="url"
                className="input"
                value={issuerUrl}
                onChange={(e) => setIssuerUrl(e.target.value)}
                placeholder="https://airline.example/pass/..."
              />
              <p className="field-hint">
                Recommended for passes with rotating barcodes or airline wallet apps. Restricted to
                your selected recipients.
              </p>
            </div>
          )}
        </fieldset>

        <fieldset className="form-section">
          <legend className="field-label">
            <span style={{ display: "inline-flex", alignItems: "center", gap: 6 }}>
              <UsersIcon size={16} />
              <span>Ticket holder(s)</span>
            </span>
          </legend>
          <p className="field-hint">
            Assigning a holder helps travelers find their ticket. It does not transfer ownership
            with the issuer.
          </p>
          <div className="ticket-member-grid" role="group" aria-label="Ticket holders">
            {memberList.map((member) => {
              const id = member.user.id;
              const name = member.user.displayName?.trim() || member.user.username;
              const isSelf = id === uploaderId;
              return (
                <label key={`holder-${id}`} className="booking-check-item">
                  <input
                    type="checkbox"
                    checked={holderIds.includes(id)}
                    onChange={() => toggleHolder(id)}
                  />
                  <span className="booking-check-copy">
                    <span className="booking-check-title">
                      {name}
                      {isSelf ? " (you)" : ""}
                    </span>
                    <span className="booking-check-sub">
                      {ROLE_LABELS[member.role] ?? member.role}
                    </span>
                  </span>
                </label>
              );
            })}
          </div>
        </fieldset>

        <fieldset className="form-section">
          <div className="field-label-row">
            <legend className="field-label">
              <span style={{ display: "inline-flex", alignItems: "center", gap: 6 }}>
                <LockIcon size={16} />
                <span>Who can open this ticket</span>
              </span>
            </legend>
            {recipientsCustomized && (
              <button
                type="button"
                className="btn-link"
                onClick={syncRecipientsToHolders}
              >
                Match holders
              </button>
            )}
          </div>
          <p className="field-hint">
            Private by default. Only you and the people checked below can open this file or link
            (viewers can be granted read access).
          </p>

          <div className="ticket-member-grid" role="group" aria-label="Ticket recipients">
            {uploaderId && (
              <label className="booking-check-item booking-check-item--disabled">
                <input type="checkbox" checked disabled readOnly />
                <span className="booking-check-copy">
                  <span className="booking-check-title">
                    {getMemberDisplayName(uploaderId, membersById, currentUser)} (you)
                  </span>
                  <span className="booking-check-sub">Uploader - always has access</span>
                </span>
              </label>
            )}

            {otherMembers.map((member) => {
              const id = member.user.id;
              const name = member.user.displayName?.trim() || member.user.username;
              const isHolder = holderIds.includes(id);
              return (
                <label key={`recipient-${id}`} className="booking-check-item">
                  <input
                    type="checkbox"
                    checked={recipientIds.includes(id)}
                    onChange={() => toggleRecipient(id)}
                  />
                  <span className="booking-check-copy">
                    <span className="booking-check-title">{name}</span>
                    <span className="booking-check-sub">
                      {ROLE_LABELS[member.role] ?? member.role}
                      {isHolder ? " · Assigned holder" : ""}
                    </span>
                  </span>
                </label>
              );
            })}
          </div>
        </fieldset>

        <div className="ticket-sharing-summary" role="region" aria-label="Sharing summary">
          <span className="ticket-sharing-summary-title">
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
            <div className="ticket-sharing-warning" role="note">
              <AlertIcon size={16} style={{ flexShrink: 0, marginTop: 2 }} />
              <span>
                {holderIds.length > 1
                  ? "This PDF stays as one file. Everyone with access will be able to view every page, including other travelers' tickets."
                  : "Everyone selected above can open every page of this PDF file."}
              </span>
            </div>
          )}

          {revokedRecipients.length > 0 && (
            <div className="ticket-sharing-warning" role="note">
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
