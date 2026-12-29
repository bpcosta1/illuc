import { AlertIcon } from "./Icons";
import { Modal } from "./Modal";
import { btnClass, dialogActionsClass, inlineBannerClass } from "./uiClasses";

interface ConfirmDialogProps {
  title: string;
  message: string;
  confirmLabel: string;
  cancelLabel?: string;
  destructive?: boolean;
  busy?: boolean;
  error?: string | null;
  onConfirm: () => void;
  onCancel: () => void;
}

export function ConfirmDialog({
  title,
  message,
  confirmLabel,
  cancelLabel = "Cancel",
  destructive = false,
  busy = false,
  error = null,
  onConfirm,
  onCancel,
}: ConfirmDialogProps) {
  return (
    <Modal
      title={title}
      onClose={busy ? () => undefined : onCancel}
      size="compact"
      footer={
        <div className={dialogActionsClass}>
          <button type="button" className={btnClass("secondary")} onClick={onCancel} disabled={busy}>
            {cancelLabel}
          </button>
          <button
            type="button"
            className={btnClass(destructive ? "danger" : "primary")}
            onClick={onConfirm}
            disabled={busy}
          >
            {busy ? "Working..." : confirmLabel}
          </button>
        </div>
      }
    >
      <p className="m-0 mb-4 text-[0.90625rem] leading-[1.5] text-text-primary wrap-anywhere">{message}</p>
      {error && (
        <div className={inlineBannerClass("error")} role="alert">
          <AlertIcon size={18} />
          <span>{error}</span>
        </div>
      )}
    </Modal>
  );
}
