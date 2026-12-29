import { useEffect, useId, useRef, type ReactNode } from "react";
import { CloseIcon } from "./Icons";

interface ModalProps {
  title: string;
  subtitle?: string;
  onClose: () => void;
  size?: "compact" | "medium" | "wide";
  children: ReactNode;
  footer?: ReactNode;
  classes?: { backdrop?: string; panel?: string; header?: string; title?: string; footer?: string };
}

const FOCUSABLE_SELECTOR =
  'a[href], button:not([disabled]), input:not([disabled]):not([type="hidden"]), textarea:not([disabled]), select:not([disabled]), [tabindex]:not([tabindex="-1"])';

export function Modal({
  title,
  subtitle,
  onClose,
  size = "medium",
  children,
  footer,
  classes,
}: ModalProps) {
  const titleId = useId();
  const panelRef = useRef<HTMLDivElement>(null);
  const bodyRef = useRef<HTMLDivElement>(null);
  const onCloseRef = useRef(onClose);

  useEffect(() => {
    onCloseRef.current = onClose;
  }, [onClose]);

  useEffect(() => {
    const previousFocus = document.activeElement as HTMLElement | null;
    const prevOverflow = document.body.style.overflow;
    document.body.style.overflow = "hidden";

    const handleKeyDown = (event: KeyboardEvent) => {
      // The portalled picker has its own focus scope and Escape handler.
      if (event.target instanceof Element && event.target.closest(".picker-popover")) return;
      if (event.key === "Escape") {
        if (event.defaultPrevented) {
          return;
        }
        event.stopPropagation();
        onCloseRef.current();
        return;
      }

      if (event.key === "Tab" && panelRef.current) {
        const focusables = Array.from(
          panelRef.current.querySelectorAll<HTMLElement>(FOCUSABLE_SELECTOR),
        ).filter((el) => el.tabIndex !== -1);
        if (focusables.length === 0) return;

        const first = focusables[0]!;
        const last = focusables[focusables.length - 1]!;
        const active = document.activeElement as HTMLElement | null;

        if (event.shiftKey) {
          if (!active || active === first || !panelRef.current.contains(active)) {
            event.preventDefault();
            last.focus();
          }
        } else if (active === last || (active && !panelRef.current.contains(active))) {
          event.preventDefault();
          first.focus();
        }
      }
    };
    window.addEventListener("keydown", handleKeyDown);

    const bodyFocusTarget = bodyRef.current?.querySelector<HTMLElement>("[data-initial-focus]") ??
      bodyRef.current?.querySelector<HTMLElement>(
      'input:not([disabled]):not([type="hidden"]), textarea:not([disabled]), select:not([disabled]), button:not([disabled])',
    );
    const fallbackTarget = panelRef.current?.querySelector<HTMLElement>(FOCUSABLE_SELECTOR);
    if (bodyFocusTarget) {
      bodyFocusTarget.focus();
    } else if (fallbackTarget) {
      fallbackTarget.focus();
    } else {
      panelRef.current?.focus();
    }

    return () => {
      document.body.style.overflow = prevOverflow;
      window.removeEventListener("keydown", handleKeyDown);
      previousFocus?.focus?.();
    };
  }, []);

  return (
    <div
      className={`modal-backdrop ${classes?.backdrop ?? ""}`}
      role="presentation"
      onMouseDown={(event) => {
        if (event.target === event.currentTarget) {
          onCloseRef.current();
        }
      }}
    >
      <div
        ref={panelRef}
        className={`modal-panel modal-panel--${size} ${classes?.panel ?? ""}`}
        role="dialog"
        aria-modal="true"
        aria-labelledby={titleId}
        tabIndex={-1}
      >
        <div className={`modal-header ${classes?.header ?? ""}`}>
          <div className="modal-header-copy">
            <h2 id={titleId} className={`modal-title ${classes?.title ?? ""}`}>
              {title}
            </h2>
            {subtitle && <p className="modal-subtitle">{subtitle}</p>}
          </div>
          <button
            type="button"
            className="btn-icon"
            onClick={() => onCloseRef.current()}
            aria-label="Close dialog"
          >
            <CloseIcon size={20} />
          </button>
        </div>
        <div ref={bodyRef} className="modal-body">
          {children}
        </div>
        {footer && <div className={`modal-footer ${classes?.footer ?? ""}`}>{footer}</div>}
      </div>
    </div>
  );
}
