import type { ApiClient } from "../../api/client";
import type { TripMember, TripSnapshot, UserSummary } from "../../api/types";
import type { TripDaySlot } from "../../lib/dates";
import { ConfirmDialog } from "../ConfirmDialog";
import { BookingFormModal } from "./BookingFormModal";
import { TicketFormModal } from "./TicketFormModal";
import type { useBookingMutations } from "./useBookingMutations";

interface BookingMutationDialogsProps {
  mutations: ReturnType<typeof useBookingMutations>;
  api: ApiClient | null;
  snapshot?: TripSnapshot;
  daySlots: TripDaySlot[];
  online: boolean;
  members: TripMember[];
  currentUser: UserSummary | null;
  onSnapshot?: (snapshot: TripSnapshot) => void;
  onReloadLatest?: () => Promise<TripSnapshot | null>;
  onOpenBooking: (bookingId: string) => void;
  flashStatus: (message: string) => void;
  fetchTickets: () => Promise<void>;
}

export function BookingMutationDialogs({
  mutations, api, snapshot, daySlots, online, members, currentUser, onSnapshot,
  onReloadLatest, onOpenBooking, flashStatus, fetchTickets,
}: BookingMutationDialogsProps) {
  const {
    bookingEditor, setBookingEditor, ticketEditor, setTicketEditor,
  } = mutations;

  return (
    <>
      {bookingEditor && api && snapshot && (
        <BookingFormModal
          mode={bookingEditor.mode}
          api={api}
          snapshot={snapshot}
          daySlots={daySlots}
          initialBooking={bookingEditor.mode === "edit" ? bookingEditor.booking : undefined}
          defaultCategory={
            bookingEditor.mode === "create" ? bookingEditor.defaultCategory : undefined
          }
          online={online}
          onClose={() => setBookingEditor(null)}
          onReloadedSnapshot={(latest) => {
            onSnapshot?.(latest);
            void fetchTickets();
          }}
          onSaved={(updated, savedId) => {
            onSnapshot?.(updated);
            if (savedId) {
              onOpenBooking(savedId);
            }
            flashStatus(
              bookingEditor.mode === "edit" ? "Booking updated." : "Booking added.",
            );
            void fetchTickets();
          }}
          onReloadLatest={onReloadLatest}
        />
      )}

      {ticketEditor && api && snapshot && (
        <TicketFormModal
          mode={ticketEditor.mode}
          api={api}
          snapshot={snapshot}
          daySlots={daySlots}
          members={members}
          currentUser={currentUser}
          online={online}
          initialBookingId={ticketEditor.mode === "create" ? ticketEditor.bookingId : undefined}
          initialTicket={ticketEditor.mode === "edit" ? ticketEditor.ticket : undefined}
          onClose={() => setTicketEditor(null)}
          onIntermediateSnapshot={onSnapshot}
          onSaved={(updated, bookingId) => {
            onSnapshot?.(updated);
            onOpenBooking(bookingId);
            flashStatus(
              ticketEditor.mode === "edit" ? "Pass updated." : "Pass added.",
            );
            void fetchTickets();
          }}
          onReloadLatest={onReloadLatest}
        />
      )}
    </>
  );
}

export function BookingDeletionDialogs({ mutations }: Pick<BookingMutationDialogsProps, "mutations">) {
  const { bookingDeletion, ticketDeletion, unavailableUploads } = mutations;

  return (
    <>
      {unavailableUploads.bookingId && (
        <ConfirmDialog
          title="Delete unavailable uploads?"
          message="Permanently remove uploads from former members and viewers on this booking. The booking and its itinerary links stay in place."
          confirmLabel="Delete uploads"
          destructive
          busy={unavailableUploads.busy}
          error={unavailableUploads.error}
          onCancel={unavailableUploads.close}
          onConfirm={unavailableUploads.confirm}
        />
      )}

      {bookingDeletion.booking && (
        <ConfirmDialog
          title={`Delete "${bookingDeletion.booking.title}"?`}
          message={
            bookingDeletion.attachedTicketCount > 0
              ? "This booking still has attached tickets. Delete all tickets on this booking first before removing the booking."
              : "This removes the booking from the trip while leaving linked plan stops in place."
          }
          confirmLabel="Delete booking"
          destructive
          busy={bookingDeletion.busy}
          error={bookingDeletion.error}
          onConfirm={() => void bookingDeletion.confirm()}
          onCancel={bookingDeletion.close}
        />
      )}

      {ticketDeletion.ticket && (
        <ConfirmDialog
          title={`Delete ticket "${ticketDeletion.ticket.label}"?`}
          message="This removes the ticket for everyone who had access. Copies already saved offline on other devices cannot be recalled."
          confirmLabel="Delete ticket"
          destructive
          busy={ticketDeletion.busy}
          error={ticketDeletion.error}
          onConfirm={() => void ticketDeletion.confirm()}
          onCancel={ticketDeletion.close}
        />
      )}
    </>
  );
}
