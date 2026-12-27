import type { StopCategory } from "../../api/types";

/**
 * Unified Add menu entry points for the Bookings destination (Refs #6).
 *
 * Integration seam with #3 (Separate visits, stays and transportation):
 * - Today, `stay` and `transportation` delegate to the baseline `BookingFormModal`
 *   with `lodging` and `flight` categories.
 * - When #3 lands dedicated trip-level Stay and Transportation editors (including
 *   the "Show on itinerary" toggle and multi-segment support), pass `openStayEditor`
 *   and `openTransportationEditor` through `BookingAddHandlers` without changing
 *   the shell or menu structure.
 */
export type BookingAddKind = "reservation" | "stay" | "transportation" | "file_link";

export interface BookingAddOption {
  kind: BookingAddKind;
  label: string;
  description: string;
}

export const BOOKING_ADD_OPTIONS: readonly BookingAddOption[] = [
  {
    kind: "reservation",
    label: "Reservation",
    description: "Dining, museum, tour, or event confirmation",
  },
  {
    kind: "stay",
    label: "Stay",
    description: "Hotel, apartment, or lodging confirmation",
  },
  {
    kind: "transportation",
    label: "Transportation",
    description: "Flight, train, bus, ferry, or transfer confirmation",
  },
  {
    kind: "file_link",
    label: "File or link",
    description: "Upload a PDF or image pass, or save an issuer link",
  },
] as const;

export interface BookingAddHandlers {
  openReservationForm: (defaultCategory: StopCategory) => void;
  openPassForm: () => void;
  /** Optional #3 join: dedicated trip-level Stay editor. */
  openStayEditor?: () => void;
  /** Optional #3 join: dedicated trip-level Transportation editor. */
  openTransportationEditor?: () => void;
}

export function dispatchBookingAddAction(
  kind: BookingAddKind,
  handlers: BookingAddHandlers,
): void {
  switch (kind) {
    case "reservation":
      handlers.openReservationForm("activity");
      return;
    case "stay":
      if (handlers.openStayEditor) {
        handlers.openStayEditor();
      } else {
        handlers.openReservationForm("lodging");
      }
      return;
    case "transportation":
      if (handlers.openTransportationEditor) {
        handlers.openTransportationEditor();
      } else {
        handlers.openReservationForm("flight");
      }
      return;
    case "file_link":
      handlers.openPassForm();
      return;
  }
}
