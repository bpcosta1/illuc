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

const modalPanelSizeClasses = {
  compact: "min-[640px]:max-w-[480px]",
  medium: "min-[640px]:max-w-[600px]",
  wide: "min-[640px]:max-w-[760px]",
} as const;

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
      className={`modal-backdrop fixed inset-0 z-100 bg-[rgba(15,15,15,0.54)] flex items-end justify-center p-0 min-[640px]:items-center min-[640px]:p-6 ${classes?.backdrop ?? ""}`}
      role="presentation"
      onMouseDown={(event) => {
        if (event.target === event.currentTarget) {
          onCloseRef.current();
        }
      }}
    >
      <div
        ref={panelRef}
        className={`modal-panel w-full max-h-[94dvh] bg-surface text-text-primary border border-solid border-divider rounded-t-surface rounded-b-none shadow-dialog flex flex-col overflow-hidden min-[640px]:rounded-surface min-[640px]:max-h-[90dvh] ${modalPanelSizeClasses[size]} ${classes?.panel ?? ""}`}
        role="dialog"
        aria-modal="true"
        aria-labelledby={titleId}
        tabIndex={-1}
      >
        <div
          className={`flex items-start justify-between gap-3 pt-4 px-4 sm:px-6 pb-3.5 border-b [border-bottom-style:solid] border-b-divider ${classes?.header ?? ""}`}
        >
          <div className="min-w-0">
            <h2
              id={titleId}
              className={`m-0 wrap-anywhere text-[1.125rem] leading-[1.28] tracking-[-0.025em] font-bold ${classes?.title ?? ""}`}
            >
              {title}
            </h2>
            {subtitle && (
              <p className="mt-[3px] mx-0 mb-0 text-[0.8125rem] leading-[1.4] text-text-secondary wrap-anywhere">
                {subtitle}
              </p>
            )}
          </div>
          <button
            type="button"
            className="inline-flex items-center justify-center size-12 flex-none p-0 border border-solid border-transparent rounded-[10px] -mt-2 -mr-2 bg-transparent text-text-secondary [transition:background-color_var(--transition-fast),color_var(--transition-fast)] enabled:[&:hover]:bg-surface-subtle enabled:[&:hover]:text-text-primary"
            onClick={() => onCloseRef.current()}
            aria-label="Close dialog"
          >
            <CloseIcon size={20} />
          </button>
        </div>
        <div
          ref={bodyRef}
          className="modal-body flex-1 overflow-y-auto overscroll-contain px-4 sm:px-6 py-5 [scrollbar-width:thin] [scrollbar-color:var(--scrollbar-thumb)_transparent]"
        >
          {children}
        </div>
        {footer && (
          <div
            className={`px-4 sm:px-6 pt-3 pb-[max(12px,env(safe-area-inset-bottom))] border-t [border-top-style:solid] border-t-divider bg-surface [&_.btn]:min-h-12 [&_.btn]:px-4 [&_.btn]:py-0 [&_.btn]:text-[0.84375rem] ${classes?.footer ?? ""}`}
          >
            {footer}
          </div>
        )}
      </div>
    </div>
  );
}
