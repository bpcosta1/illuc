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
  const slot = initialDayDate
    ? daySlots.find((item) => item.date === initialDayDate)
    : null;
  const dayIndex = slot ? daySlots.indexOf(slot) : -1;
  const dayNum = slot ? (slot.dayNumber ?? dayIndex + 1) : null;

  const title = dayNum ? `Share Day ${dayNum}` : "Share itinerary";
  const subtitle = initialDayDate
    ? `${formatLocalDateLong(initialDayDate)} · ${snapshot.trip.title}`
    : snapshot.trip.title;

  return (
    <Modal title={title} subtitle={subtitle} size="compact" onClose={onClose}>
      <ItinerarySharePanel
        snapshot={snapshot}
        daySlots={daySlots}
        initialScope={initialDayDate ? "day" : "trip"}
        initialDayDate={initialDayDate}
        allowDaySwitch={false}
      />
    </Modal>
  );
}
