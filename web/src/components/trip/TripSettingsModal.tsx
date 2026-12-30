import type { TripSnapshot } from "../../api/types";
import type { TripDaySlot } from "../../lib/dates";
import { Modal } from "../Modal";
import { ItinerarySharePanel } from "./ItinerarySharePanel";

interface TripSettingsModalProps {
  snapshot: TripSnapshot;
  daySlots: readonly TripDaySlot[];
  selectedDay?: string;
  onClose: () => void;
}

export function TripSettingsModal({
  snapshot,
  daySlots,
  selectedDay,
  onClose,
}: TripSettingsModalProps) {
  const initialDayDate =
    selectedDay && selectedDay !== "all" ? selectedDay : (daySlots[0]?.date ?? null);
  const initialScope =
    selectedDay && selectedDay !== "all" && initialDayDate ? "day" : "trip";

  return (
    <Modal
      title="Trip settings"
      subtitle={snapshot.trip.title}
      size="compact"
      onClose={onClose}
    >
      <section aria-labelledby="trip-export-share-heading" className="flex flex-col gap-3.5">
        <h3
          id="trip-export-share-heading"
          className="m-0 text-[0.9375rem] font-semibold tracking-[-0.015em] text-text-primary"
        >
          Export &amp; share
        </h3>
        <ItinerarySharePanel
          snapshot={snapshot}
          daySlots={daySlots}
          initialScope={initialScope}
          initialDayDate={initialDayDate}
          allowDaySwitch
        />
      </section>
    </Modal>
  );
}
