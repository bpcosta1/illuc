import { useId, useMemo, useState } from "react";
import type { TripSnapshot } from "../../api/types";
import { copyTextToClipboard } from "../../lib/clipboard";
import { formatLocalDateLong, type TripDaySlot } from "../../lib/dates";
import {
  DIRECTIONS_PROVIDERS,
  type DirectionsProvider,
} from "../../lib/directions";
import {
  buildGmailShareUrl,
  buildItineraryIcs,
  buildMailtoShareUrl,
  buildTelegramShareUrl,
  buildWhatsAppShareUrl,
  DEFAULT_ITINERARY_SHARE_OPTIONS,
  downloadTextFile,
  formatItineraryShare,
  type ItineraryShareFormat,
  type ItineraryShareOptions,
  type ItineraryShareScope,
} from "../../lib/itineraryShare";
import {
  CalendarIcon,
  CheckIcon,
  CopyIcon,
  DownloadIcon,
  MailIcon,
  ShareIcon,
  TelegramIcon,
  WhatsAppIcon,
} from "../Icons";
import {
  btnClass,
  checkboxRowClass,
  fieldHintClass,
  fieldLabelClass,
  inlineBannerClass,
  inputClass,
} from "../uiClasses";

const shareTileClass =
  "inline-flex flex-col items-center justify-center gap-1.5 min-h-14 px-2 py-2 border border-solid border-divider " +
  "rounded-xl bg-surface text-text-primary text-[0.75rem] font-semibold no-underline cursor-pointer " +
  "[transition:background-color_var(--transition-fast),border-color_var(--transition-fast)] " +
  "[&:hover]:bg-surface-subtle [&:hover]:border-text-secondary/50";

const formatSegClass =
  "inline-flex p-0.5 rounded-full border border-solid border-divider bg-surface-subtle " +
  "[&_button]:min-h-7 [&_button]:px-3 [&_button]:py-0 [&_button]:border-0 [&_button]:rounded-full " +
  "[&_button]:bg-transparent [&_button]:text-text-secondary [&_button]:text-[0.75rem] [&_button]:font-semibold " +
  "[&_button]:cursor-pointer [&_button[aria-pressed=true]]:bg-surface [&_button[aria-pressed=true]]:text-text-primary " +
  "[&_button[aria-pressed=true]]:[box-shadow:0_1px_3px_rgba(0,0,0,0.12)]";

export interface ItinerarySharePanelProps {
  snapshot: TripSnapshot;
  daySlots: readonly TripDaySlot[];
  initialScope?: ItineraryShareScope;
  initialDayDate?: string | null;
}

export function ItinerarySharePanel({
  snapshot,
  daySlots,
  initialScope,
  initialDayDate,
}: ItinerarySharePanelProps) {
  const daySelectId = useId();
  const providerSelectId = useId();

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
  const [previewFormat, setPreviewFormat] =
    useState<ItineraryShareFormat>("whatsapp");
  const [options, setOptions] = useState<ItineraryShareOptions>(
    DEFAULT_ITINERARY_SHARE_OPTIONS,
  );
  const [statusMessage, setStatusMessage] = useState<string | null>(null);
  const [copiedKey, setCopiedKey] = useState<string | null>(null);

  const effectiveScope: ItineraryShareScope =
    daySlots.length === 0 ? "trip" : scope;
  const effectiveDayDate =
    effectiveScope === "day"
      ? selectedDayDate && daySlots.some((slot) => slot.date === selectedDayDate)
        ? selectedDayDate
        : (daySlots[0]?.date ?? null)
      : null;

  const whatsappOutput = useMemo(
    () =>
      formatItineraryShare(
        snapshot,
        daySlots,
        effectiveScope,
        effectiveDayDate,
        "whatsapp",
        options,
      ),
    [snapshot, daySlots, effectiveScope, effectiveDayDate, options],
  );

  const plainOutput = useMemo(
    () =>
      formatItineraryShare(
        snapshot,
        daySlots,
        effectiveScope,
        effectiveDayDate,
        "plain",
        options,
      ),
    [snapshot, daySlots, effectiveScope, effectiveDayDate, options],
  );

  const markdownOutput = useMemo(
    () =>
      formatItineraryShare(
        snapshot,
        daySlots,
        effectiveScope,
        effectiveDayDate,
        "markdown",
        options,
      ),
    [snapshot, daySlots, effectiveScope, effectiveDayDate, options],
  );

  const activeOutput =
    previewFormat === "whatsapp"
      ? whatsappOutput
      : previewFormat === "markdown"
        ? markdownOutput
        : plainOutput;

  const whatsAppUrl = useMemo(
    () => buildWhatsAppShareUrl(whatsappOutput.text),
    [whatsappOutput.text],
  );
  const gmailUrl = useMemo(
    () => buildGmailShareUrl(plainOutput.subject, plainOutput.text),
    [plainOutput.subject, plainOutput.text],
  );
  const mailtoUrl = useMemo(
    () => buildMailtoShareUrl(plainOutput.subject, plainOutput.text),
    [plainOutput.subject, plainOutput.text],
  );
  const telegramUrl = useMemo(
    () => buildTelegramShareUrl(whatsappOutput.text),
    [whatsappOutput.text],
  );

  const canWebShare =
    typeof navigator !== "undefined" && typeof navigator.share === "function";

  function flash(message: string, key?: string) {
    setStatusMessage(message);
    if (key) {
      setCopiedKey(key);
      window.setTimeout(() => {
        setCopiedKey((prev) => (prev === key ? null : prev));
      }, 2000);
    }
    window.setTimeout(() => {
      setStatusMessage((prev) => (prev === message ? null : prev));
    }, 3200);
  }

  async function handleCopy(text: string, key: string, message: string) {
    const ok = await copyTextToClipboard(text);
    if (ok) {
      flash(message, key);
    } else {
      flash("Could not copy to clipboard. Select the preview text instead.");
    }
  }

  async function handleNativeShare() {
    if (canWebShare) {
      try {
        await navigator.share({
          title: activeOutput.subject,
          text: activeOutput.text,
        });
        return;
      } catch (err) {
        if (err instanceof DOMException && err.name === "AbortError") {
          return;
        }
      }
    }
    await handleCopy(activeOutput.text, "more", "Itinerary copied to clipboard.");
  }

  function handleDownload(kind: "txt" | "md" | "ics") {
    if (kind === "txt") {
      downloadTextFile(
        `${plainOutput.filenameBase}.txt`,
        `${plainOutput.text}\n`,
        "text/plain;charset=utf-8",
      );
      flash(`Downloaded ${plainOutput.filenameBase}.txt.`);
      return;
    }
    if (kind === "md") {
      downloadTextFile(
        `${markdownOutput.filenameBase}.md`,
        `${markdownOutput.text}\n`,
        "text/markdown;charset=utf-8",
      );
      flash(`Downloaded ${markdownOutput.filenameBase}.md.`);
      return;
    }
    const ics = buildItineraryIcs(
      snapshot,
      daySlots,
      effectiveScope,
      effectiveDayDate,
      options,
    );
    downloadTextFile(
      `${plainOutput.filenameBase}.ics`,
      ics,
      "text/calendar;charset=utf-8",
    );
    flash(`Downloaded ${plainOutput.filenameBase}.ics.`);
  }

  return (
    <div className="flex flex-col gap-4">
      <p className="m-0 text-[0.875rem] leading-[1.45] text-text-secondary">
        Share a clean, read-only itinerary through messaging or email. Recipients
        do not need an Illuc account.
      </p>

      {statusMessage && (
        <div className={inlineBannerClass("info", "py-2.5 px-3.5 text-[0.84375rem]")} role="status">
          <CheckIcon size={16} />
          <span>{statusMessage}</span>
        </div>
      )}

      {/* Scope & day selector */}
      {daySlots.length > 0 && (
        <div className="flex flex-col gap-2.5">
          <div className="flex flex-wrap items-center justify-between gap-2">
            <span className={fieldLabelClass}>What to share</span>
            <div className={formatSegClass} role="group" aria-label="Share scope">
              <button
                type="button"
                aria-pressed={effectiveScope === "day"}
                onClick={() => setScope("day")}
              >
                Single day
              </button>
              <button
                type="button"
                aria-pressed={effectiveScope === "trip"}
                onClick={() => setScope("trip")}
              >
                Whole trip ({daySlots.length} {daySlots.length === 1 ? "day" : "days"})
              </button>
            </div>
          </div>

          {effectiveScope === "day" && (
            <div className="flex flex-col gap-1">
              <label htmlFor={daySelectId} className="sr-only">
                Choose day to share
              </label>
              <select
                id={daySelectId}
                className={inputClass({ size: "compact", width: "w-full" })}
                value={effectiveDayDate ?? ""}
                onChange={(event) => setSelectedDayDate(event.target.value)}
              >
                {daySlots.map((slot, index) => {
                  const dayPrefix =
                    slot.dayNumber != null
                      ? `Day ${slot.dayNumber}`
                      : `Day ${index + 1}`;
                  const label = [
                    `${dayPrefix} - ${formatLocalDateLong(slot.date)}`,
                    slot.title?.trim() ? slot.title.trim() : null,
                  ]
                    .filter(Boolean)
                    .join(": ");
                  return (
                    <option key={slot.date} value={slot.date}>
                      {label}
                    </option>
                  );
                })}
              </select>
            </div>
          )}
        </div>
      )}

      {/* Privacy & included details */}
      <fieldset className="m-0 flex flex-col gap-2 rounded-button border border-solid border-divider bg-surface-subtle px-3.5 py-3">
        <legend className="sr-only">Included itinerary details</legend>
        <div className="flex flex-wrap items-center justify-between gap-2">
          <label className={`${checkboxRowClass} min-h-8 text-[0.875rem] font-medium`}>
            <input
              type="checkbox"
              checked={options.includeDirections}
              onChange={(event) =>
                setOptions((prev) => ({
                  ...prev,
                  includeDirections: event.target.checked,
                }))
              }
            />
            <span>Include directions links</span>
          </label>
          {options.includeDirections && (
            <div className="inline-flex items-center gap-1.5">
              <label
                htmlFor={providerSelectId}
                className="text-[0.75rem] font-medium text-text-secondary"
              >
                Maps app
              </label>
              <select
                id={providerSelectId}
                className={inputClass({ size: "xs", width: "w-auto" })}
                value={options.directionsProvider}
                onChange={(event) =>
                  setOptions((prev) => ({
                    ...prev,
                    directionsProvider: event.target.value as DirectionsProvider,
                  }))
                }
              >
                {DIRECTIONS_PROVIDERS.map((provider) => (
                  <option key={provider.id} value={provider.id}>
                    {provider.label}
                  </option>
                ))}
              </select>
            </div>
          )}
        </div>

        <label className={`${checkboxRowClass} min-h-8 text-[0.875rem] font-medium`}>
          <input
            type="checkbox"
            checked={options.includeNotes}
            onChange={(event) =>
              setOptions((prev) => ({
                ...prev,
                includeNotes: event.target.checked,
              }))
            }
          />
          <span>Include notes</span>
        </label>

        <label className={`${checkboxRowClass} min-h-8 text-[0.875rem] font-medium`}>
          <input
            type="checkbox"
            checked={options.includeBookingReferences}
            onChange={(event) =>
              setOptions((prev) => ({
                ...prev,
                includeBookingReferences: event.target.checked,
              }))
            }
          />
          <span>Include booking references</span>
        </label>

        <p className={fieldHintClass}>
          Booking references, private notes, and tickets are excluded by default.
          Tickets and private files are never exported.
        </p>
      </fieldset>

      {/* Share targets */}
      <div className="flex flex-col gap-2">
        <span className={fieldLabelClass}>Share via</span>
        <div className="grid grid-cols-3 gap-2 min-[480px]:grid-cols-5">
          <a
            className={shareTileClass}
            href={whatsAppUrl}
            target="_blank"
            rel="noopener noreferrer"
          >
            <WhatsAppIcon size={18} />
            <span>WhatsApp</span>
          </a>
          <a
            className={shareTileClass}
            href={gmailUrl}
            target="_blank"
            rel="noopener noreferrer"
          >
            <MailIcon size={18} />
            <span>Gmail</span>
          </a>
          <a className={shareTileClass} href={mailtoUrl}>
            <MailIcon size={18} />
            <span>Email</span>
          </a>
          <a
            className={shareTileClass}
            href={telegramUrl}
            target="_blank"
            rel="noopener noreferrer"
          >
            <TelegramIcon size={18} />
            <span>Telegram</span>
          </a>
          {canWebShare ? (
            <button
              type="button"
              className={shareTileClass}
              onClick={() => void handleNativeShare()}
            >
              <ShareIcon size={18} />
              <span>More</span>
            </button>
          ) : (
            <button
              type="button"
              className={shareTileClass}
              onClick={() =>
                void handleCopy(
                  activeOutput.text,
                  "tile-copy",
                  "Itinerary copied to clipboard.",
                )
              }
            >
              {copiedKey === "tile-copy" ? (
                <CheckIcon size={18} />
              ) : (
                <CopyIcon size={18} />
              )}
              <span>{copiedKey === "tile-copy" ? "Copied" : "Copy"}</span>
            </button>
          )}
        </div>
      </div>

      {/* Live preview */}
      <div className="flex flex-col gap-2">
        <div className="flex flex-wrap items-center justify-between gap-2">
          <div className={formatSegClass} role="group" aria-label="Preview format">
            <button
              type="button"
              aria-pressed={previewFormat === "whatsapp"}
              onClick={() => setPreviewFormat("whatsapp")}
            >
              WhatsApp
            </button>
            <button
              type="button"
              aria-pressed={previewFormat === "plain"}
              onClick={() => setPreviewFormat("plain")}
            >
              Plain text
            </button>
            <button
              type="button"
              aria-pressed={previewFormat === "markdown"}
              onClick={() => setPreviewFormat("markdown")}
            >
              Markdown
            </button>
          </div>
          <button
            type="button"
            className={btnClass("secondary", { compact: true, minHeight: "min-h-8" })}
            onClick={() =>
              void handleCopy(
                activeOutput.text,
                "preview",
                "Itinerary copied to clipboard.",
              )
            }
          >
            {copiedKey === "preview" ? (
              <CheckIcon size={14} />
            ) : (
              <CopyIcon size={14} />
            )}
            <span>{copiedKey === "preview" ? "Copied" : "Copy text"}</span>
          </button>
        </div>

        <pre
          className="m-0 max-h-56 overflow-auto rounded-field border border-solid border-divider bg-canvas p-3 text-[0.8125rem] leading-[1.5] text-text-primary whitespace-pre-wrap break-words font-sans tabular-nums"
          aria-label="Itinerary preview"
        >
          {activeOutput.text}
        </pre>
      </div>

      {/* Export files */}
      <div className="flex flex-col gap-2 pt-3 border-t border-solid border-t-divider">
        <span className={fieldLabelClass}>Export file</span>
        <div className="flex flex-wrap gap-2">
          <button
            type="button"
            className={btnClass("secondary", { compact: true })}
            onClick={() => handleDownload("txt")}
          >
            <DownloadIcon size={15} />
            <span>Text (.txt)</span>
          </button>
          <button
            type="button"
            className={btnClass("secondary", { compact: true })}
            onClick={() => handleDownload("md")}
          >
            <DownloadIcon size={15} />
            <span>Markdown (.md)</span>
          </button>
          <button
            type="button"
            className={btnClass("secondary", { compact: true })}
            onClick={() => handleDownload("ics")}
          >
            <CalendarIcon size={15} />
            <span>Calendar (.ics)</span>
          </button>
        </div>
      </div>
    </div>
  );
}
