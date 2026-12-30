import type { Dispatch, SetStateAction } from "react";
import type { TripBooking } from "../../api/types";
import { createEmptyBookingDraft, type BookingDraft } from "../../lib/drafts";
import { ExternalLinkIcon, PlusIcon, TicketIcon, TrashIcon } from "../Icons";
import {
  sectionClasses,
  sectionHeaderClasses,
  sectionTitleClasses,
} from "./sectionClasses";
import {
  btnClass,
  btnLinkClass,
  checkboxRowClass,
  fieldClass,
  fieldErrorClass,
  fieldGrid2Class,
  fieldHintClass,
  fieldLabelClass,
  inputClass,
  metaTextClass,
} from "../uiClasses";

interface StopBookingFieldsProps {
  setNewBookings: Dispatch<SetStateAction<BookingDraft[]>>;
  tripBookings: TripBooking[];
  linkedBookingIds: Set<string>;
  ticketLabelsByBookingId: Map<string, string[]>;
  toggleLinkedBooking: (bookingId: string) => void;
  onOpenBooking: ((bookingId: string) => void) | undefined;
  onClose: () => void;
  newBookings: BookingDraft[];
  removeNewBooking: (clientKey: string) => void;
  formId: string;
  updateNewBooking: (clientKey: string, patch: Partial<BookingDraft>) => void;
  errorFor: (field: string) => string | undefined;
}

export function StopBookingFields({
  setNewBookings,
  tripBookings,
  linkedBookingIds,
  ticketLabelsByBookingId,
  toggleLinkedBooking,
  onOpenBooking,
  onClose,
  newBookings,
  removeNewBooking,
  formId,
  updateNewBooking,
  errorFor,
}: StopBookingFieldsProps) {
  return (
    <>
      {/* Link ticket / booking */}
      <fieldset className={sectionClasses}>
        <div className={sectionHeaderClasses}>
          <legend className={sectionTitleClasses}>
            <TicketIcon size={17} />
            <span>Link ticket</span>
          </legend>
          <button
            type="button"
            className={btnClass("secondary", { compact: true })}
            onClick={() =>
              setNewBookings((prev) => [...prev, createEmptyBookingDraft()])
            }
          >
            <PlusIcon size={16} />
            <span>Add reference</span>
          </button>
        </div>

        {tripBookings.length > 0 && (
          <ul
            className="m-0 flex list-none flex-col gap-1.5 p-0"
            aria-label="Trip tickets and bookings"
          >
            {tripBookings.map((booking) => {
              const checked = linkedBookingIds.has(booking.id);
              const ticketLabels =
                ticketLabelsByBookingId.get(booking.id) ?? [];
              const ticketSummary =
                ticketLabels.length > 0
                  ? ticketLabels.length === 1
                    ? `Ticket: ${ticketLabels[0]}`
                    : `${ticketLabels.length} tickets (${ticketLabels.slice(0, 2).join(", ")}${ticketLabels.length > 2 ? "..." : ""})`
                  : null;
              return (
                <li
                  key={booking.id}
                  className="flex items-center justify-between gap-2 rounded-[12px] border border-solid border-divider bg-surface px-2.5 py-2"
                >
                  <label className={`${checkboxRowClass} min-w-0 flex-1`}>
                    <input
                      type="checkbox"
                      checked={checked}
                      onChange={() => toggleLinkedBooking(booking.id)}
                    />
                    <span className="flex min-w-0 flex-col gap-0.5">
                      <strong>{booking.title}</strong>
                      <span className={metaTextClass}>
                        {[
                          ticketSummary,
                          booking.provider,
                          booking.referenceCode,
                        ]
                          .filter(Boolean)
                          .join(" · ")}
                      </span>
                    </span>
                  </label>
                  {onOpenBooking && (
                    <button
                      type="button"
                      className={btnLinkClass()}
                      onClick={() => {
                        onClose();
                        onOpenBooking(booking.id);
                      }}
                    >
                      <ExternalLinkIcon size={13} />
                      <span>Open</span>
                    </button>
                  )}
                </li>
              );
            })}
          </ul>
        )}

        {tripBookings.length === 0 && newBookings.length === 0 && (
          <p className={fieldHintClass}>
            Link an existing ticket from the Tickets tab, or add a confirmation
            reference here. Tickets stay saved even if you remove this stop.
          </p>
        )}

        {newBookings.length > 0 && (
          <div className="flex flex-col gap-4">
            {newBookings.map((booking, index) => (
              <div
                key={booking.clientKey}
                className="flex flex-col gap-3 rounded-field bg-surface-subtle p-4"
              >
                <div className="flex items-center justify-between gap-2">
                  <span className="text-[0.8125rem] font-semibold tracking-[0.04em] text-text-secondary uppercase">
                    New booking {index + 1}
                  </span>
                  <button
                    type="button"
                    className={btnClass("ghost-danger", { compact: true })}
                    onClick={() => removeNewBooking(booking.clientKey)}
                    aria-label={`Remove new booking ${index + 1}`}
                  >
                    <TrashIcon size={15} />
                    <span>Remove</span>
                  </button>
                </div>

                <div className={fieldGrid2Class}>
                  <div className={fieldClass}>
                    <label
                      htmlFor={`${formId}-bk-ref-${index}`}
                      className={fieldLabelClass}
                    >
                      Reference code
                    </label>
                    <input
                      id={`${formId}-bk-ref-${index}`}
                      type="text"
                      className={inputClass({ className: "font-mono" })}
                      value={booking.referenceCode}
                      onChange={(e) =>
                        updateNewBooking(booking.clientKey, {
                          referenceCode: e.target.value,
                        })
                      }
                      placeholder="e.g. ZX94KP"
                      maxLength={120}
                    />
                    {errorFor(`newBookings[${index}].referenceCode`) && (
                      <p className={fieldErrorClass} role="alert">
                        {errorFor(`newBookings[${index}].referenceCode`)}
                      </p>
                    )}
                  </div>

                  <div className={fieldClass}>
                    <label
                      htmlFor={`${formId}-bk-prov-${index}`}
                      className={fieldLabelClass}
                    >
                      Provider
                    </label>
                    <input
                      id={`${formId}-bk-prov-${index}`}
                      type="text"
                      className={inputClass()}
                      value={booking.provider}
                      onChange={(e) =>
                        updateNewBooking(booking.clientKey, {
                          provider: e.target.value,
                        })
                      }
                      placeholder="e.g. TAP Air Portugal"
                      maxLength={200}
                    />
                  </div>
                </div>

                <div className={fieldGrid2Class}>
                  <div className={fieldClass}>
                    <label
                      htmlFor={`${formId}-bk-url-${index}`}
                      className={fieldLabelClass}
                    >
                      Booking link
                    </label>
                    <input
                      id={`${formId}-bk-url-${index}`}
                      type="url"
                      className={inputClass()}
                      value={booking.url}
                      onChange={(e) =>
                        updateNewBooking(booking.clientKey, {
                          url: e.target.value,
                        })
                      }
                      placeholder="https://..."
                      maxLength={2048}
                    />
                    {errorFor(`newBookings[${index}].url`) && (
                      <p className={fieldErrorClass} role="alert">
                        {errorFor(`newBookings[${index}].url`)}
                      </p>
                    )}
                  </div>

                  <div className={fieldClass}>
                    <label
                      htmlFor={`${formId}-bk-notes-${index}`}
                      className={fieldLabelClass}
                    >
                      Booking note
                    </label>
                    <input
                      id={`${formId}-bk-notes-${index}`}
                      type="text"
                      className={inputClass()}
                      value={booking.notes}
                      onChange={(e) =>
                        updateNewBooking(booking.clientKey, {
                          notes: e.target.value,
                        })
                      }
                      placeholder="Seat 14A, free cancellation until Oct 1"
                      maxLength={2000}
                    />
                  </div>
                </div>
              </div>
            ))}
          </div>
        )}
      </fieldset>
    </>
  );
}
