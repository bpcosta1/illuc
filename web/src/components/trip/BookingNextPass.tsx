import type { Ticket } from "../../api/types";
import { ExternalLinkIcon, TicketIcon } from "../Icons";
import { formatFileSize, formatTicketMediaLabel, sanitizeHttpUrl, type NextRelevantTicket } from "./bookingsModel";

interface BookingNextPassProps {
  nextTicket: NextRelevantTicket;
  matchingCount: number;
  holder: string;
  online: boolean;
  onChoose: () => void;
  onOpenFile: (ticket: Ticket, title: string, holder: string) => void;
}

const openButtonClass = "inline-flex items-center justify-center gap-2 min-h-10 px-[18px] py-0 rounded-pill border border-solid border-transparent bg-on-action text-action text-[0.875rem] font-semibold no-underline [transition:opacity_var(--transition-fast)] [&:hover:not(:disabled)]:opacity-90 disabled:opacity-50 disabled:cursor-not-allowed";

export function BookingNextPass({
  nextTicket, matchingCount, holder, online, onChoose, onOpenFile,
}: BookingNextPassProps) {
  const { ticket, resolved } = nextTicket;
  const safeUrl = sanitizeHttpUrl(ticket.url);
  const isFile = Boolean(ticket.mediaType);
  const size = formatFileSize(ticket.sizeBytes);
  let sourceLabel = "Issuer link (online)";
  if (matchingCount > 1) {
    sourceLabel = `${matchingCount} matching passes`;
  } else if (!online) {
    sourceLabel = "Offline - reconnect to open";
  } else if (isFile) {
    sourceLabel = [formatTicketMediaLabel(ticket), size].filter(Boolean).join(" · ");
  }

  return (
    <div className="mt-0.5 mr-3 mb-1.5 ml-[68px] flex flex-wrap items-center justify-between gap-3 rounded-2xl bg-action px-3.5 py-3 text-on-action [@media(max-width:480px)]:ml-3" role="region" aria-label="Next pass">
      <div className="flex min-w-0 flex-[1_1_180px] flex-col gap-0.5">
        <span className="inline-flex items-center gap-1.5 text-[0.8125rem] font-bold">
          <TicketIcon size={15} />
          <span>Next pass</span>
        </span>
        <span className="text-[0.8125rem] tabular-nums opacity-85 wrap-anywhere">
          {holder} · {sourceLabel}
        </span>
      </div>
      <div className="flex items-center gap-2">
        {matchingCount > 1 ? (
          <button
            type="button"
            className={openButtonClass}
            onClick={onChoose}
          >
            Choose pass
          </button>
        ) : isFile ? (
          <button
            type="button"
            className={openButtonClass}
            disabled={!online}
            onClick={() => onOpenFile(ticket, resolved.booking.title, holder)}
          >
            <TicketIcon size={15} />
            <span>Open pass</span>
          </button>
        ) : online && safeUrl ? (
          <a
            href={safeUrl}
            target="_blank"
            rel="noopener noreferrer"
            className={openButtonClass}
          >
            <ExternalLinkIcon size={15} />
            <span>Open in issuer app</span>
          </a>
        ) : null}
      </div>
    </div>
  );
}
