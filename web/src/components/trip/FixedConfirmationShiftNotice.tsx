import { AlertIcon } from "../Icons";

interface FixedConfirmationShiftNoticeProps {
  title?: string;
  warnings: readonly string[];
  requireAcknowledge?: boolean;
  acknowledged?: boolean;
  onAcknowledgeChange?: (checked: boolean) => void;
  acknowledgeLabel?: string;
}

export function FixedConfirmationShiftNotice({
  title = "Fixed confirmations",
  warnings,
  requireAcknowledge = false,
  acknowledged = false,
  onAcknowledgeChange,
  acknowledgeLabel = "I understand confirmed reservation dates and times will not be changed automatically",
}: FixedConfirmationShiftNoticeProps) {
  if (warnings.length === 0) return null;

  return (
    <div className="fixed-shift-notice" role="region" aria-label={title}>
      <div className="fixed-shift-notice-header">
        <AlertIcon size={16} />
        <strong>{title}</strong>
      </div>
      <div className="fixed-shift-notice-body">
        {warnings.map((line) => (
          <p key={line} className="fixed-shift-notice-line">
            {line}
          </p>
        ))}
      </div>
      {requireAcknowledge && onAcknowledgeChange && (
        <label className="checkbox-row">
          <input
            type="checkbox"
            checked={acknowledged}
            onChange={(event) => onAcknowledgeChange(event.target.checked)}
          />
          <span>{acknowledgeLabel}</span>
        </label>
      )}
    </div>
  );
}
