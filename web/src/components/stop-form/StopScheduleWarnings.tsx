import type { Dispatch, SetStateAction } from "react";
import type {
  ItineraryStop,
  TravelLegMode,
  TripSnapshot,
} from "../../api/types";
import type {
  CandidateNeighborPreview,
  NeighborScheduleIssue,
} from "../../lib/schedulePlanning";
import { FixedConfirmationShiftNotice } from "../trip/FixedConfirmationShiftNotice";
import { ScheduleImpactPreview } from "../trip/ScheduleImpactPreview";

interface StopScheduleWarningsProps {
  bookingTimingWarnings: string[];
  neighborPreview: CandidateNeighborPreview;
  keptConflicts: Set<string>;
  setKeptConflicts: Dispatch<SetStateAction<Set<string>>>;
  handleAdjustFromPreview: (issue: NeighborScheduleIssue) => void;
  initialStop: ItineraryStop | undefined;
  onMoveStop: ((stop: ItineraryStop) => void) | undefined;
  onClose: () => void;
  onTravelPreferenceSaved: ((snapshot: TripSnapshot) => void) | undefined;
  saving: boolean;
  savePreviewMode: (
    fromEndpoint: string,
    toEndpoint: string,
    mode: TravelLegMode,
    manualDurationMinutes?: number | null,
  ) => Promise<void>;
}

export function StopScheduleWarnings({
  bookingTimingWarnings,
  neighborPreview,
  keptConflicts,
  setKeptConflicts,
  handleAdjustFromPreview,
  initialStop,
  onMoveStop,
  onClose,
  onTravelPreferenceSaved,
  saving,
  savePreviewMode,
}: StopScheduleWarningsProps) {
  return (
    <>
      {bookingTimingWarnings.length > 0 && (
        <FixedConfirmationShiftNotice
          title="Confirmed booking times stay preserved"
          warnings={bookingTimingWarnings}
        />
      )}

      {(neighborPreview.previousIssue || neighborPreview.nextIssue) && (
        <ScheduleImpactPreview
          preview={neighborPreview}
          keptIds={keptConflicts}
          onKeepConflict={(issueId) =>
            setKeptConflicts((prev) => new Set(prev).add(issueId))
          }
          onAdjustTime={handleAdjustFromPreview}
          onMoveStop={
            initialStop && onMoveStop
              ? () => {
                  onClose();
                  onMoveStop(initialStop);
                }
              : undefined
          }
          onChangeMode={
            initialStop && onTravelPreferenceSaved && !saving
              ? savePreviewMode
              : undefined
          }
        />
      )}
    </>
  );
}
