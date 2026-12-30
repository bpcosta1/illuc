import type { Dispatch, SetStateAction } from "react";
import type { BookingDraft } from "../../lib/drafts";

interface CreateStopBookingActionsOptions {
  setNewBookings: Dispatch<SetStateAction<BookingDraft[]>>;
  setLinkedBookingIds: Dispatch<SetStateAction<Set<string>>>;
}

export function createStopBookingActions({
  setNewBookings,
  setLinkedBookingIds,
}: CreateStopBookingActionsOptions) {
  const updateNewBooking = (
    clientKey: string,
    patch: Partial<BookingDraft>,
  ) => {
    setNewBookings((prev) =>
      prev.map((item) =>
        item.clientKey === clientKey ? { ...item, ...patch } : item,
      ),
    );
  };

  const removeNewBooking = (clientKey: string) => {
    setNewBookings((prev) =>
      prev.filter((item) => item.clientKey !== clientKey),
    );
  };

  const toggleLinkedBooking = (bookingId: string) => {
    setLinkedBookingIds((prev) => {
      const next = new Set(prev);
      if (next.has(bookingId)) next.delete(bookingId);
      else next.add(bookingId);
      return next;
    });
  };

  return {
    updateNewBooking,
    removeNewBooking,
    toggleLinkedBooking,
  };
}
