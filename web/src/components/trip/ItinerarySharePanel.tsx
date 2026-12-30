import { useMemo, useState } from "react";
import type { TripSnapshot } from "../../api/types";
import { formatLocalDatePill, type TripDaySlot } from "../../lib/dates";
import {
  buildGmailShareUrl,
  buildMailtoShareUrl,
  buildRedactedItinerary,
  buildTelegramShareUrl,
  buildWhatsAppShareUrl,
  createItineraryPdfFile,
  downloadItineraryPdf,
  openItineraryPdfPreview,
  type ItineraryShareScope,
} from "../../lib/itineraryShare";
import {
  GmailBrandLogo,
  MailBrandLogo,
  PdfDocumentBadge,
  TelegramBrandLogo,
  WhatsAppBrandLogo,
} from "../BrandAppIcons";
import { CheckIcon, DownloadIcon, ShareIcon } from "../Icons";

const appButtonClass =
  "group flex flex-col items-center gap-2 border-0 bg-transparent p-1 text-center cursor-pointer " +
  "focus-visible:outline-none focus-visible:[&_span:first-child]:ring-2 focus-visible:[&_span:first-child]:ring-action focus-visible:[&_span:first-child]:ring-offset-2";

const appCircleWrapClass =
  "inline-flex size-[54px] items-center justify-center rounded-full shadow-[0_2px_8px_rgba(0,0,0,0.08)] " +
  "[transition:transform_160ms_cubic-bezier(0.22,1,0.36,1),box-shadow_160ms_ease] " +
  "group-hover:-translate-y-0.5 group-hover:shadow-[0_6px_14px_rgba(0,0,0,0.12)] group-active:scale-[0.96]";

const appLabelClass =
  "text-[0.75rem] font-medium leading-[1.2] text-text-secondary group-hover:text-text-primary " +
  "[transition:color_150ms_ease]";

const dayChipClass = (active: boolean) =>
  "flex-none inline-flex items-center min-h-8 px-3 rounded-pill border border-solid text-[0.8125rem] " +
  "cursor-pointer whitespace-nowrap [transition:background-color_150ms_ease,border-color_150ms_ease,color_150ms_ease] " +
  (active
    ? "border-action bg-action text-on-action font-semibold"
    : "border-divider bg-surface text-text-secondary font-medium hover:bg-surface-subtle hover:text-text-primary");

export interface ItinerarySharePanelProps {
  snapshot: TripSnapshot;
  daySlots: readonly TripDaySlot[];
  initialScope?: ItineraryShareScope;
  initialDayDate?: string | null;
  allowDaySwitch?: boolean;
}

export function ItinerarySharePanel({
  snapshot,
  daySlots,
  initialScope,
  initialDayDate,
  allowDaySwitch = false,
}: ItinerarySharePanelProps) {
  const resolvedDefaultDay = useMemo(() => {
    if (initialDayDate && daySlots.some((slot) => slot.date === initialDayDate)) {
      return initialDayDate;
    }
    return daySlots[0]?.date ?? null;
  }, [daySlots, initialDayDate]);

  const [scope, setScope] = useState<ItineraryShareScope>(() => {
    if (initialScope) return initialScope;
    return resolvedDefaultDay ? "day" : "trip";
  });
  const [selectedDayDate, setSelectedDayDate] = useState<string | null>(
    resolvedDefaultDay,
  );
  const [statusMessage, setStatusMessage] = useState<string | null>(null);
  const [downloaded, setDownloaded] = useState(false);

  const effectiveScope: ItineraryShareScope =
    daySlots.length === 0 ? "trip" : scope;
  const effectiveDayDate =
    effectiveScope === "day"
      ? selectedDayDate && daySlots.some((slot) => slot.date === selectedDayDate)
        ? selectedDayDate
        : (daySlots[0]?.date ?? null)
      : null;

  const doc = useMemo(
    () =>
      buildRedactedItinerary(
        snapshot,
        daySlots,
        effectiveScope,
        effectiveDayDate,
      ),
    [snapshot, daySlots, effectiveScope, effectiveDayDate],
  );

  function flash(message: string) {
    setStatusMessage(message);
    window.setTimeout(() => {
      setStatusMessage((prev) => (prev === message ? null : prev));
    }, 3600);
  }

  function handleDownload() {
    downloadItineraryPdf(doc);
    setDownloaded(true);
    flash(`Downloaded ${doc.filename}.`);
    window.setTimeout(() => setDownloaded(false), 2000);
  }

  function handlePreviewPdf() {
    openItineraryPdfPreview(doc);
  }

  function handleShareViaApp(app: "whatsapp" | "gmail" | "telegram" | "email") {
    downloadItineraryPdf(doc);
    if (app === "whatsapp") {
      window.open(buildWhatsAppShareUrl(doc.shareMessage), "_blank", "noopener,noreferrer");
      flash(`PDF downloaded - attach ${doc.filename} in WhatsApp.`);
      return;
    }
    if (app === "gmail") {
      window.open(buildGmailShareUrl(doc.subject, doc.shareMessage), "_blank", "noopener,noreferrer");
      flash(`PDF downloaded - attach ${doc.filename} in Gmail.`);
      return;
    }
    if (app === "telegram") {
      window.open(buildTelegramShareUrl(doc.shareMessage), "_blank", "noopener,noreferrer");
      flash(`PDF downloaded - attach ${doc.filename} in Telegram.`);
      return;
    }
    window.location.href = buildMailtoShareUrl(doc.subject, doc.shareMessage);
    flash(`PDF downloaded - attach ${doc.filename} to your email.`);
  }

  async function handleNativeShare() {
    const file = createItineraryPdfFile(doc);
    if (
      typeof navigator !== "undefined" &&
      typeof navigator.share === "function"
    ) {
      const canShareFile =
        typeof navigator.canShare === "function" &&
        navigator.canShare({ files: [file] });
      try {
        if (canShareFile) {
          await navigator.share({
            title: doc.subject,
            text: doc.shareMessage,
            files: [file],
          });
          return;
        }
        downloadItineraryPdf(doc);
        await navigator.share({
          title: doc.subject,
          text: doc.shareMessage,
        });
        return;
      } catch (err) {
        if (err instanceof DOMException && err.name === "AbortError") {
          return;
        }
      }
    }
    handleDownload();
  }

  const metaSummary = [
    doc.dateBadge,
    doc.totalStops === 1 ? "1 stop" : `${doc.totalStops} stops`,
  ].join(" · ");

  return (
    <div className="flex flex-col gap-5">
      {allowDaySwitch && daySlots.length > 0 && (
        <div
          className="flex items-center gap-1.5 overflow-x-auto pb-0.5 [scrollbar-width:none] [&::-webkit-scrollbar]:hidden"
          role="group"
          aria-label="Choose itinerary scope"
        >
          <button
            type="button"
            className={dayChipClass(effectiveScope === "trip")}
            aria-pressed={effectiveScope === "trip"}
            onClick={() => setScope("trip")}
          >
            Full trip
          </button>
          {daySlots.map((slot, index) => {
            const pill = formatLocalDatePill(slot.date);
            const active =
              effectiveScope === "day" && effectiveDayDate === slot.date;
            return (
              <button
                key={slot.date}
                type="button"
                className={dayChipClass(active)}
                aria-pressed={active}
                onClick={() => {
                  setScope("day");
                  setSelectedDayDate(slot.date);
                }}
              >
                Day {slot.dayNumber ?? index + 1} · {pill.monthDay}
              </button>
            );
          })}
        </div>
      )}

      {/* PDF Document Bar */}
      <div className="flex items-center gap-3 rounded-2xl border border-solid border-divider bg-canvas p-2 pl-3 shadow-[0_1px_2px_rgba(0,0,0,0.03)]">
        <button
          type="button"
          className="flex min-w-0 flex-1 items-center gap-3 border-0 bg-transparent p-0 text-left cursor-pointer group"
          title="Preview PDF in a new tab"
          onClick={handlePreviewPdf}
        >
          <span className="flex-none [transition:transform_160ms_ease] group-hover:scale-[1.04]">
            <PdfDocumentBadge size={38} />
          </span>
          <span className="min-w-0 flex-1 flex flex-col gap-0.5">
            <span className="truncate text-[0.875rem] font-semibold leading-[1.3] text-text-primary group-hover:underline">
              {doc.filename}
            </span>
            <span className="truncate text-[0.75rem] leading-[1.3] text-text-secondary tabular-nums">
              {metaSummary}
            </span>
          </span>
        </button>

        <button
          type="button"
          className="inline-flex flex-none items-center justify-center gap-1.5 min-h-10 px-4 rounded-xl border-0 bg-action text-on-action text-[0.84375rem] font-semibold cursor-pointer [transition:background-color_150ms_ease,transform_120ms_ease] hover:bg-action-hover active:scale-[0.98]"
          onClick={handleDownload}
        >
          {downloaded ? <CheckIcon size={15} /> : <DownloadIcon size={15} />}
          <span>{downloaded ? "Saved" : "Download"}</span>
        </button>
      </div>

      {/* Brand App Share Row */}
      <div className="flex flex-col gap-3">
        <span className="text-[0.9375rem] font-semibold tracking-[-0.015em] text-text-primary">
          Share to
        </span>
        <div className="grid grid-cols-5 gap-1.5">
          <button
            type="button"
            className={appButtonClass}
            onClick={() => handleShareViaApp("whatsapp")}
          >
            <span className={appCircleWrapClass}>
              <WhatsAppBrandLogo size={54} />
            </span>
            <span className={appLabelClass}>WhatsApp</span>
          </button>

          <button
            type="button"
            className={appButtonClass}
            onClick={() => handleShareViaApp("gmail")}
          >
            <span className={appCircleWrapClass}>
              <GmailBrandLogo size={54} />
            </span>
            <span className={appLabelClass}>Gmail</span>
          </button>

          <button
            type="button"
            className={appButtonClass}
            onClick={() => handleShareViaApp("telegram")}
          >
            <span className={appCircleWrapClass}>
              <TelegramBrandLogo size={54} />
            </span>
            <span className={appLabelClass}>Telegram</span>
          </button>

          <button
            type="button"
            className={appButtonClass}
            onClick={() => handleShareViaApp("email")}
          >
            <span className={appCircleWrapClass}>
              <MailBrandLogo size={54} />
            </span>
            <span className={appLabelClass}>Email</span>
          </button>

          <button
            type="button"
            className={appButtonClass}
            onClick={() => void handleNativeShare()}
          >
            <span
              className={`${appCircleWrapClass} bg-surface-subtle border border-solid border-divider text-text-primary`}
            >
              <ShareIcon size={22} />
            </span>
            <span className={appLabelClass}>More</span>
          </button>
        </div>
      </div>

      {statusMessage && (
        <p
          className="m-0 rounded-xl bg-surface-subtle px-3 py-2 text-[0.8125rem] font-medium text-text-primary"
          role="status"
        >
          {statusMessage}
        </p>
      )}

      <p className="m-0 text-[0.75rem] leading-[1.45] text-text-secondary">
        Includes times, addresses and directions links. Private notes, booking
        references and tickets are excluded.
      </p>
    </div>
  );
}
