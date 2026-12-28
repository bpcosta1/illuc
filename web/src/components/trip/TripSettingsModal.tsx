import { Modal } from "../Modal";

interface TripSettingsModalProps {
  tripTitle: string;
  onClose: () => void;
}

export function TripSettingsModal({ tripTitle, onClose }: TripSettingsModalProps) {
  return (
    <Modal title="Trip settings" subtitle={tripTitle} size="medium" onClose={onClose}>
      <div className="min-h-[220px]" />
    </Modal>
  );
}
