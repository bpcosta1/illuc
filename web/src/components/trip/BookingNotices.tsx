import type { ReactNode } from "react";
import { AlertIcon, CheckIcon, RefreshIcon, TicketIcon, WifiOffIcon } from "../Icons";
import { noticeClass, noticeErrorClass, noticeLeadClass, secondaryButtonClass } from "./bookingControlStyles";

const noticeButtonClass = `${secondaryButtonClass} min-h-9 px-3.5 text-[0.84375rem]`;

function BookingNotice({
  icon,
  children,
  action,
  error = false,
  live = false,
}: {
  icon: ReactNode;
  children: ReactNode;
  action?: ReactNode;
  error?: boolean;
  live?: boolean;
}) {
  return (
    <div
      className={error ? noticeErrorClass : noticeClass}
      role={error ? "alert" : "status"}
      aria-live={live ? "polite" : undefined}
    >
      <span className={noticeLeadClass}>
        {icon}
        <span>{children}</span>
      </span>
      {action}
    </div>
  );
}

interface BookingNoticesProps {
  online: boolean;
  isLegacyMode: boolean;
  hasSnapshot: boolean;
  ticketsSupported: boolean;
  ticketsLoading: boolean;
  ticketsError: string | null;
  statusMessage: string | null;
  actionError: string | null;
  conflictNotice: string | null;
  reloading: boolean;
  canReload: boolean;
  onReload: () => void;
  onDismissError: () => void;
  onRetryTickets: () => void;
}

export function BookingNotices({
  online, isLegacyMode, hasSnapshot, ticketsSupported, ticketsLoading, ticketsError,
  statusMessage, actionError, conflictNotice, reloading, canReload, onReload,
  onDismissError, onRetryTickets,
}: BookingNoticesProps) {
  if (online && !statusMessage && !actionError && !conflictNotice && !ticketsError &&
      !isLegacyMode && ticketsSupported) {
    return null;
  }

  return (
    <div className="flex flex-col gap-2">
      {!online && (
        <BookingNotice icon={<WifiOffIcon size={17} />}>
          You are offline. Saved confirmation references stay available to copy, while
          editing bookings and opening remote pass files require a connection.
        </BookingNotice>
      )}

      {!ticketsSupported && !isLegacyMode && (
        <BookingNotice icon={<TicketIcon size={17} />}>
          Pass uploads are not enabled on this server version. Confirmation references and
          links remain available.
        </BookingNotice>
      )}

      {isLegacyMode && hasSnapshot && (
        <BookingNotice icon={<TicketIcon size={17} />}>
          Showing confirmation references from plan stops (legacy server compatibility mode).
        </BookingNotice>
      )}

      {conflictNotice && (
        <BookingNotice
          error
          icon={<AlertIcon size={17} />}
          action={canReload && (
            <button type="button" className={noticeButtonClass} onClick={onReload} disabled={reloading || !online}>
              <RefreshIcon size={15} />
              <span>{reloading ? "Reloading..." : "Reload latest"}</span>
            </button>
          )}
        >
          {conflictNotice}
        </BookingNotice>
      )}

      {actionError && (
        <BookingNotice
          error
          icon={<AlertIcon size={17} />}
          action={<button type="button" className={noticeButtonClass} onClick={onDismissError}>Dismiss</button>}
        >
          {actionError}
        </BookingNotice>
      )}

      {ticketsError && (
        <BookingNotice
          error
          icon={<AlertIcon size={17} />}
          action={(
            <button type="button" className={noticeButtonClass} onClick={onRetryTickets} disabled={ticketsLoading || !online}>
              <RefreshIcon size={15} />
              <span>Retry</span>
            </button>
          )}
        >
          {ticketsError}
        </BookingNotice>
      )}

      {statusMessage && (
        <BookingNotice icon={<CheckIcon size={17} />} live>{statusMessage}</BookingNotice>
      )}
    </div>
  );
}
