import type { TripSnapshot } from "../../api/types";
import { formatLocalDateLong, type TripDaySlot } from "../../lib/dates";
import { Modal } from "../Modal";
import { ItinerarySharePanel } from "./ItinerarySharePanel";

interface ShareItineraryModalProps {
  snapshot: TripSnapshot;
  daySlots: readonly TripDaySlot[];
  initialDayDate: string | null;
  onClose: () => void;
}

export function ShareItineraryModal({
  snapshot,
  daySlots,
  initialDayDate,
  onClose,
}: ShareItineraryModalProps) {
  const subtitle = initialDayDate
    ? `${snapshot.trip.title} · ${formatLocalDateLong(initialDayDate)}`
    : snapshot.trip.title;

  return (
    <Modal
      title={initialDayDate ? "Share day itinerary" : "Share & export itinerary"}
      subtitle={subtitle}
      size="medium"
      onClose={onClose}
    >
      <ItinerarySharePanel
        snapshot={snapshot}
        daySlots={daySlots}
        initialScope={initialDayDate ? "day" : "trip"}
        initialDayDate={initialDayDate}
      />
    </Modal>
  );
}
