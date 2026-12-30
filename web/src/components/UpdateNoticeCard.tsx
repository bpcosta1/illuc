import { useEffect, useRef, useState } from "react";
import type { UpdateStatus } from "../api/types";
import { copyTextToClipboard } from "../lib/clipboard";
import {
  UPDATE_COMMAND,
  formatVersionLabel,
  isNewStableUpdateAvailable,
  sanitizeReleaseUrl,
} from "../lib/updates";
import { CheckIcon, CopyIcon, ExternalLinkIcon, RefreshIcon } from "./Icons";
import { metaTextClass, pillClass } from "./uiClasses";

interface UpdateNoticeCardProps {
  update: UpdateStatus;
}

export function UpdateNoticeCard({ update }: UpdateNoticeCardProps) {
  const [copyState, setCopyState] = useState<"idle" | "copied" | "failed">("idle");
  const resetTimerRef = useRef<number | null>(null);

  useEffect(() => {
    return () => {
      if (resetTimerRef.current !== null) {
        window.clearTimeout(resetTimerRef.current);
      }
    };
  }, []);

  if (!isNewStableUpdateAvailable(update)) {
    return null;
  }

  const installedLabel = formatVersionLabel(update.installedVersion);
  const latestLabel = formatVersionLabel(update.latestVersion);
  const releaseUrl = sanitizeReleaseUrl(update.releaseUrl);

  const handleCopyCommand = async () => {
    if (resetTimerRef.current !== null) {
      window.clearTimeout(resetTimerRef.current);
      resetTimerRef.current = null;
    }

    const ok = await copyTextToClipboard(UPDATE_COMMAND);
    setCopyState(ok ? "copied" : "failed");

    resetTimerRef.current = window.setTimeout(() => {
      resetTimerRef.current = null;
      setCopyState("idle");
    }, 2200);
  };

  return (
    <section
      className="w-full p-5 rounded-surface bg-surface border border-solid border-divider shadow-soft flex flex-col gap-6 min-[640px]:p-6"
      aria-labelledby="software-updates-heading"
    >
      <div className="flex items-start justify-between gap-3 flex-wrap">
        <div className="flex items-center gap-3 min-w-0">
          <span
            className="inline-flex items-center justify-center w-9 h-9 rounded-field bg-surface-subtle text-action shrink-0"
            aria-hidden="true"
          >
            <RefreshIcon size={20} />
          </span>
          <div className="flex flex-col gap-0.5 min-w-0">
            <h2
              id="software-updates-heading"
              className="m-0 text-[1.125rem] leading-[1.3] font-bold tracking-[-0.015em] text-text-primary"
            >
              Software updates
            </h2>
            <p className="m-0 text-[0.875rem] leading-[1.4] text-text-secondary wrap-anywhere tabular-nums">
              Installed version: {installedLabel}
            </p>
          </div>
        </div>

        <span
          className={pillClass(
            "sunset",
            "px-3 py-[5px] border border-solid border-[rgba(100,100,100,0.36)] [[data-resolved-theme=dark]_&]:border-[rgba(200,200,200,0.24)] whitespace-nowrap shrink-0",
          )}
        >
          Update available
        </span>
      </div>

      <div className="flex flex-col gap-3 min-w-0">
        <div className="flex items-center justify-start gap-[8px_12px] flex-wrap">
          <p className="m-0 text-[1.0625rem] leading-[1.35] font-bold text-text-primary wrap-anywhere tabular-nums">
            Illuc {latestLabel}
          </p>
          {releaseUrl && (
            <a
              href={releaseUrl}
              target="_blank"
              rel="noopener noreferrer"
              className="inline-flex items-center gap-1.5 min-h-9 px-3 py-0 rounded-pill border border-solid border-divider bg-surface-subtle text-action text-[0.8125rem] font-semibold no-underline [transition:background-color_var(--transition-fast),border-color_var(--transition-fast)] hover:bg-selected hover:border-action"
            >
              <span>Release notes</span>
              <ExternalLinkIcon size={15} />
            </a>
          )}
        </div>

        <p className="m-0 text-[1rem] leading-[1.5] text-text-primary">
          A new stable release is available.
        </p>

        <p className="m-0 text-[0.9375rem] leading-[1.5] text-text-secondary">
          {update.pinned
            ? `This instance uses a pinned image tag or digest. Update your Compose image reference to ${latestLabel} first, then run:`
            : "To update your self-hosted instance, run:"}
        </p>

        <div className="flex items-center justify-between gap-3 w-full max-w-[640px] py-2 pr-2 pl-4 rounded-field bg-surface-subtle border border-solid border-divider min-w-0 [[data-resolved-theme=dark]_&]:bg-canvas max-[520px]:flex-col max-[520px]:items-stretch max-[520px]:p-3">
          <pre className="m-0 min-w-0 flex-1 overflow-x-auto whitespace-pre-wrap break-words py-2 max-[520px]:py-1">
            <code className="font-mono text-[0.875rem] leading-[1.5] text-text-primary">
              {UPDATE_COMMAND}
            </code>
          </pre>
          <button
            type="button"
            className="inline-flex items-center justify-center gap-1.5 min-h-12 min-w-12 px-4 py-0 rounded-field border border-solid border-divider bg-surface text-text-primary text-[0.875rem] font-semibold whitespace-nowrap shrink-0 [transition:background-color_var(--transition-fast),border-color_var(--transition-fast),color_var(--transition-fast)] hover:bg-selected hover:border-action max-[520px]:w-full"
            onClick={() => void handleCopyCommand()}
            aria-label="Copy update command"
          >
            {copyState === "copied" ? (
              <>
                <CheckIcon size={16} />
                <span>Copied</span>
              </>
            ) : (
              <>
                <CopyIcon size={16} />
                <span>Copy</span>
              </>
            )}
          </button>
        </div>

        {copyState === "failed" && (
          <p className={metaTextClass} role="status">
            Could not copy automatically. Select the command above to copy it.
          </p>
        )}

        <span className="sr-only" role="status" aria-live="polite">
          {copyState === "copied" ? "Update command copied to clipboard." : ""}
        </span>
      </div>
    </section>
  );
}
