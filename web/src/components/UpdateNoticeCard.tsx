import { useEffect, useRef, useState } from "react";
import type { UpdateStatus } from "../api/types";
import {
  UPDATE_COMMAND,
  formatVersionLabel,
  isNewStableUpdateAvailable,
  sanitizeReleaseUrl,
} from "../lib/updates";
import { CheckIcon, CopyIcon, ExternalLinkIcon, RefreshIcon } from "./Icons";

interface UpdateNoticeCardProps {
  update: UpdateStatus;
}

async function copyTextToClipboard(text: string): Promise<boolean> {
  if (typeof navigator !== "undefined" && navigator.clipboard?.writeText) {
    try {
      await navigator.clipboard.writeText(text);
      return true;
    } catch {
      // Fall through to execCommand fallback for non-secure self-hosted origins.
    }
  }

  if (typeof document !== "undefined" && typeof document.execCommand === "function") {
    const textarea = document.createElement("textarea");
    textarea.value = text;
    textarea.setAttribute("readonly", "");
    textarea.style.position = "fixed";
    textarea.style.opacity = "0";
    textarea.style.pointerEvents = "none";
    document.body.appendChild(textarea);
    textarea.select();
    try {
      return document.execCommand("copy");
    } catch {
      return false;
    } finally {
      document.body.removeChild(textarea);
    }
  }

  return false;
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
      className="update-notice-card"
      aria-labelledby="software-updates-heading"
    >
      <div className="update-notice-header">
        <div className="update-notice-title-row">
          <span className="update-notice-icon" aria-hidden="true">
            <RefreshIcon size={20} />
          </span>
          <div className="update-notice-heading-group">
            <h2 id="software-updates-heading" className="update-notice-title">
              Software updates
            </h2>
            <p className="update-notice-installed tabular">
              Installed version: {installedLabel}
            </p>
          </div>
        </div>

        <span className="pill pill--sunset update-notice-pill">Update available</span>
      </div>

      <div className="update-notice-body">
        <div className="update-notice-release-row">
          <p className="update-notice-version tabular">Illuc {latestLabel}</p>
          {releaseUrl && (
            <a
              href={releaseUrl}
              target="_blank"
              rel="noopener noreferrer"
              className="update-notice-release-link"
            >
              <span>Release notes</span>
              <ExternalLinkIcon size={15} />
            </a>
          )}
        </div>

        <p className="update-notice-summary">A new stable release is available.</p>

        <p className="update-notice-instructions">
          {update.pinned
            ? `This instance uses a pinned image tag or digest. Update your Compose image reference to ${latestLabel} first, then run:`
            : "To update your self-hosted instance, run:"}
        </p>

        <div className="update-command-box">
          <pre className="update-command-pre">
            <code className="update-command-code">{UPDATE_COMMAND}</code>
          </pre>
          <button
            type="button"
            className="update-copy-btn"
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
          <p className="meta-text" role="status">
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
