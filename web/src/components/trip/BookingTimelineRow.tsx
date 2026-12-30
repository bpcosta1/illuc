import type { ReactNode } from "react";
import {
  BookingCategoryIcon,
  CheckIcon,
  ChevronRightIcon,
  CopyIcon,
} from "../Icons";
import { bookingBadgeClass } from "./bookingControlStyles";
import type { BookingTimelineEvent } from "./bookingsTimeline";

interface BookingTimelineRowProps {
  event: BookingTimelineEvent;
  selected: boolean;
  copiedId: string | null;
  onCopy: (id: string, value: string) => void;
  onOpen: (bookingId: string, stopId?: string) => void;
  nextPass?: ReactNode;
}

export function BookingTimelineRow({
  event, selected, copiedId, onCopy, onOpen, nextPass,
}: BookingTimelineRowProps) {
  const { resolved } = event;
  const refCode = resolved.booking.referenceCode;
  const copyKey = `row:${event.eventId}`;

  return (
    <li
      data-selected={selected}
      className="not-first:[border-width:1px_0_0] not-first:border-solid not-first:border-divider data-[selected=true]:not-first:border-transparent [[data-selected=true]+&]:not-first:border-transparent"
    >
      <div className="flex flex-col gap-2 py-1.5">
        <div className="flex flex-col gap-2">
          <button
            type="button"
            className={`flex w-full items-center gap-4 rounded-2xl border border-solid p-4 text-left text-text-primary [transition:background-color_var(--transition-fast),border-color_var(--transition-fast)] ${
              selected ? "border-divider bg-surface-subtle" : "border-transparent bg-transparent [&:hover]:bg-surface-subtle"
            }`}
            aria-haspopup="dialog"
            aria-expanded={selected}
            onClick={() => onOpen(resolved.booking.id, event.stop?.id)}
          >
            <span className={`inline-flex size-11 shrink-0 items-center justify-center rounded-xl text-text-primary ${
                selected ? "border border-solid border-divider bg-surface" : "bg-surface-subtle"
              }`} aria-hidden="true">
              <BookingCategoryIcon category={resolved.booking.category} size={20} />
            </span>
            <span className="flex min-w-0 flex-1 flex-col gap-0.5">
              <span className="flex flex-wrap items-center gap-2">
                <span className="text-base leading-[1.35] font-bold text-text-primary wrap-anywhere">{event.title}</span>
                {event.legLabel && (
                  <span className={bookingBadgeClass}>{event.legLabel}</span>
                )}
                {event.hasDiscrepancy && (
                  <span className={bookingBadgeClass}>Time differs</span>
                )}
              </span>
              <span className="text-[0.875rem] leading-[1.4] text-text-secondary tabular-nums wrap-anywhere">{event.scheduleLine}</span>
              {(event.routeLine || event.metaLine) && (
                <span className="text-[0.8125rem] leading-[1.4] text-text-secondary tabular-nums wrap-anywhere">
                  {[event.routeLine, event.metaLine].filter(Boolean).join(" · ")}
                </span>
              )}
            </span>
            <ChevronRightIcon size={18} className="shrink-0 text-text-secondary" />
          </button>

          {refCode && (
            <div className="mr-3 mb-1 ml-[68px] flex items-center justify-between gap-2.5 rounded-xl border border-solid border-divider bg-surface-subtle py-1.5 pr-2.5 pl-3 [@media(max-width:480px)]:ml-3">
              <code className="font-mono text-[0.875rem] font-bold tracking-[0.02em] text-text-primary tabular-nums wrap-anywhere">{refCode}</code>
              <button
                type="button"
                className="inline-flex min-h-9 cursor-pointer items-center gap-[5px] rounded-pill border border-solid border-divider bg-surface px-2.5 py-0 text-[0.8125rem] font-semibold text-text-primary [&:hover]:border-action"
                aria-label={`Copy booking reference ${refCode}`}
                onClick={(e) => {
                  e.stopPropagation();
                  onCopy(copyKey, refCode);
                }}
              >
                {copiedId === copyKey ? (
                  <>
                    <CheckIcon size={14} />
                    <span>Copied</span>
                  </>
                ) : (
                  <>
                    <CopyIcon size={14} />
                    <span>Copy</span>
                  </>
                )}
              </button>
            </div>
          )}
        </div>

        {nextPass}
      </div>
    </li>
  );
}
