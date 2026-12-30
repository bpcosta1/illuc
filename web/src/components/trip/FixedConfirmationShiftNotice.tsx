import { AlertIcon } from "../Icons";
import { checkboxRowClass } from "../uiClasses";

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
    <div
      className="flex flex-col gap-2 p-3 border border-solid border-divider rounded-button bg-surface-subtle"
      role="region"
      aria-label={title}
    >
      <div className="flex items-center gap-1.5 text-[0.875rem] text-text-primary">
        <AlertIcon size={16} />
        <strong>{title}</strong>
      </div>
      <div className="flex flex-col gap-2">
        {warnings.map((line) => (
          <p key={line} className="m-0 text-[0.8125rem] text-text-secondary">
            {line}
          </p>
        ))}
      </div>
      {requireAcknowledge && onAcknowledgeChange && (
        <label className={checkboxRowClass}>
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
