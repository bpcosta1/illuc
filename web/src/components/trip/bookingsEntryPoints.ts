import type { BookingCategory } from "../../api/types";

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
  openReservationForm: (defaultCategory: BookingCategory) => void;
  openPassForm: () => void;
  openStayEditor?: () => void;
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
        handlers.openReservationForm("stay");
      }
      return;
    case "transportation":
      if (handlers.openTransportationEditor) {
        handlers.openTransportationEditor();
      } else {
        handlers.openReservationForm("transport");
      }
      return;
    case "file_link":
      handlers.openPassForm();
      return;
  }
}
