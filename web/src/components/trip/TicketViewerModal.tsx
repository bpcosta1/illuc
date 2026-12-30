import { noticeClass, noticeErrorClass, noticeLeadClass } from "./bookingControlStyles";
import { useState } from "react";
import type { Ticket } from "../../api/types";
import { AlertIcon, ExternalLinkIcon, RefreshIcon } from "../Icons";
import { Modal } from "../Modal";
import { btnClass, dialogActionsClass, mutedCopyClass } from "../uiClasses";
import { formatFileSize, formatTicketMediaLabel, type TicketMediaType } from "./bookingsModel";

interface TicketViewerModalProps {
  ticket: Ticket;
  bookingTitle: string;
  holderLabel: string;
  objectUrl: string | null;
  mediaType: TicketMediaType | null;
  loading: boolean;
  error: string | null;
  onRetry: () => void;
  onClose: () => void;
}

function fileExtensionForMediaType(mediaType: TicketMediaType | null): string {
  if (mediaType === "application/pdf") return "pdf";
  if (mediaType === "image/jpeg") return "jpg";
  if (mediaType === "image/png") return "png";
  return "bin";
}

function buildDownloadFilename(label: string, mediaType: TicketMediaType | null): string {
  const safeBase =
    label
      .trim()
      .toLowerCase()
      .replace(/[^a-z0-9]+/g, "-")
      .replace(/^-+|-+$/g, "")
      .slice(0, 64) || "ticket";
  return `${safeBase}.${fileExtensionForMediaType(mediaType)}`;
}

export function TicketViewerModal({
  ticket,
  bookingTitle,
  holderLabel,
  objectUrl,
  mediaType,
  loading,
  error,
  onRetry,
  onClose,
}: TicketViewerModalProps) {
  const [zoomPercent, setZoomPercent] = useState(100);
  const resolvedMedia = mediaType ?? ticket.mediaType ?? null;
  const isImage = resolvedMedia === "image/jpeg" || resolvedMedia === "image/png";
  const isPdf = resolvedMedia === "application/pdf";
  const subtitleParts = [
    bookingTitle,
    holderLabel,
    formatTicketMediaLabel(ticket),
    formatFileSize(ticket.sizeBytes),
  ].filter(Boolean);

  return (
    <Modal
      title={ticket.label}
      subtitle={subtitleParts.join(" · ")}
      onClose={onClose}
      size="wide"
      footer={
        <div className="flex items-center justify-between gap-2 flex-wrap" style={{ width: "100%" }}>
          {isImage && objectUrl ? (
            <div className="flex items-center gap-2" aria-label="Zoom controls">
              <button
                type="button"
                className={btnClass("secondary", { compact: true })}
                onClick={() => setZoomPercent((prev) => Math.max(50, prev - 25))}
                disabled={zoomPercent <= 50}
                aria-label="Zoom out"
              >
                -
              </button>
              <button
                type="button"
                className={btnClass("secondary", { compact: true, className: "tabular-nums" })}
                onClick={() => setZoomPercent(100)}
                aria-label="Reset zoom"
              >
                {zoomPercent}%
              </button>
              <button
                type="button"
                className={btnClass("secondary", { compact: true })}
                onClick={() => setZoomPercent((prev) => Math.min(250, prev + 25))}
                disabled={zoomPercent >= 250}
                aria-label="Zoom in"
              >
                +
              </button>
            </div>
          ) : (
            <span />
          )}

          <div className={dialogActionsClass}>
            {objectUrl && (
              <>
                <a
                  href={objectUrl}
                  target="_blank"
                  rel="noopener noreferrer"
                  className={btnClass("secondary", { compact: true })}
                >
                  <ExternalLinkIcon size={15} />
                  <span>Open in new tab</span>
                </a>
                <a
                  href={objectUrl}
                  download={buildDownloadFilename(ticket.label, resolvedMedia)}
                  className={btnClass("secondary", { compact: true })}
                >
                  Download
                </a>
              </>
            )}
            <button type="button" className={btnClass("primary", { compact: true })} onClick={onClose}>
              Done
            </button>
          </div>
        </div>
      }
    >
      {loading && (
        <div className={noticeClass} role="status">
          <span>Loading ticket file...</span>
        </div>
      )}

      {error && (
        <div className={noticeErrorClass} role="alert">
          <span className={noticeLeadClass}>
            <AlertIcon size={18} />
            <span>{error}</span>
          </span>
          <button
            type="button"
            className={btnClass("secondary", { compact: true })}
            onClick={onRetry}
          >
            <RefreshIcon size={15} />
            <span>Retry</span>
          </button>
        </div>
      )}

      {!loading && !error && objectUrl && (
        <div className="flex items-center justify-center min-h-90 max-h-[68vh] overflow-auto rounded-field border border-solid
               border-divider bg-white p-3">
          {isImage ? (
            <img
              src={objectUrl}
              alt={`${ticket.label} for ${holderLabel}`}
              className="block max-w-none h-auto origin-[center_top] [transition:width_var(--transition-fast)]"
              style={{ width: `${zoomPercent}%` }}
            />
          ) : isPdf ? (
            <object
              data={objectUrl}
              type="application/pdf"
              aria-label={`${ticket.label} PDF preview`}
              className="w-full h-[min(64vh,640px)] border-0 rounded-lg"
            >
              <p className={mutedCopyClass}>
                Inline PDF preview is unavailable in this browser. Use Open in new tab or Download
                below.
              </p>
            </object>
          ) : (
            <p className={mutedCopyClass}>
              Preview unavailable for this format. Use Open in new tab or Download below.
            </p>
          )}
        </div>
      )}
    </Modal>
  );
}
