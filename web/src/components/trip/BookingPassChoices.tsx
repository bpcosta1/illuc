import type { Ticket } from "../../api/types";
import { ExternalLinkIcon } from "../Icons";
import { Modal } from "../Modal";
import { bookingPillActionClass, ticketListClass } from "./bookingControlStyles";
import { formatTicketMediaLabel, sanitizeHttpUrl, type NextRelevantTicket } from "./bookingsModel";

interface BookingPassChoicesProps {
  nextTickets: NextRelevantTicket[];
  online: boolean;
  getHolderName: (ticket: Ticket) => string;
  onClose: () => void;
  onOpenFile: (ticket: Ticket, title: string, holder: string) => void;
}


export function BookingPassChoices({
  nextTickets, online, getHolderName, onClose, onOpenFile,
}: BookingPassChoicesProps) {
  return (
    <Modal title="Choose pass" onClose={onClose}>
      <ul className={ticketListClass}>
        {nextTickets.map(({ ticket, resolved, stop }) => {
          const holder = getHolderName(ticket);
          const url = sanitizeHttpUrl(ticket.url);
          const sourceLabel = url
            ? "Issuer link (external)"
            : `Original ${formatTicketMediaLabel(ticket)}${online ? "" : " (offline)"}`;
          const label = [
            ticket.label,
            holder === ticket.label ? null : holder,
            stop?.title ?? resolved.booking.title,
            sourceLabel,
          ]
            .filter(Boolean)
            .join(" · ");
          return (
            <li key={ticket.id}>
              {url ? (
                <a
                  className={bookingPillActionClass}
                  href={url}
                  target="_blank"
                  rel="noopener noreferrer"
                >
                  <ExternalLinkIcon size={14} />
                  <span>{label}</span>
                </a>
              ) : (
                <button
                  type="button"
                  className={bookingPillActionClass}
                  disabled={!online}
                  onClick={() => {
                    onClose();
                    onOpenFile(ticket, resolved.booking.title, holder);
                  }}
                >
                  {label}
                </button>
              )}
            </li>
          );
        })}
      </ul>
    </Modal>
  );
}
