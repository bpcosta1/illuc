import { useState } from "react";
import type { PlaceEnrichment } from "../../api/types";
import { ClockIcon, GlobeIcon, LinkIcon } from "../Icons";

interface PlaceEnrichmentCardProps {
  enrichment?: PlaceEnrichment;
  placeName: string;
  online: boolean;
  loading?: boolean;
}

function formatWheelchairLabel(value?: string): string | null {
  switch (value?.toLowerCase()) {
    case "yes":
      return "Wheelchair accessible";
    case "limited":
      return "Limited wheelchair access";
    case "no":
      return "Not wheelchair accessible";
    default:
      return null;
  }
}

function formatHostLabel(url: string): string {
  try {
    return new URL(url).hostname.replace(/^www\./i, "");
  } catch {
    return "Website";
  }
}

export function PlaceEnrichmentCard({
  enrichment,
  placeName,
  online,
  loading = false,
}: PlaceEnrichmentCardProps) {
  const [failedImageUrl, setFailedImageUrl] = useState<string | null>(null);

  if (!enrichment && loading && online) {
    return (
      <div
        className="mt-2.5 pt-2.5 border-t border-divider flex flex-col sm:flex-row gap-3 items-start min-w-0"
        role="status"
        aria-label="Loading place information"
      >
        <div className="shrink-0 w-full sm:w-28 h-28 sm:h-24 rounded-field bg-surface-subtle animate-pulse motion-reduce:animate-none" />
        <div className="flex-1 min-w-0 w-full flex flex-col gap-2 py-0.5">
          <div className="h-3 w-11/12 rounded bg-surface-subtle animate-pulse motion-reduce:animate-none" />
          <div className="h-3 w-4/5 rounded bg-surface-subtle animate-pulse motion-reduce:animate-none" />
          <div className="h-3 w-2/5 rounded bg-surface-subtle animate-pulse motion-reduce:animate-none" />
          <div className="flex gap-2 pt-0.5">
            <div className="h-2.5 w-20 rounded-full bg-surface-subtle animate-pulse motion-reduce:animate-none" />
            <div className="h-2.5 w-16 rounded-full bg-surface-subtle animate-pulse motion-reduce:animate-none" />
          </div>
        </div>
      </div>
    );
  }

  if (!enrichment) return null;

  const showImage = Boolean(
    online && enrichment.imageUrl && failedImageUrl !== enrichment.imageUrl,
  );
  const wheelchairLabel = formatWheelchairLabel(enrichment.wheelchair);
  const hasFacts = Boolean(
    enrichment.openingHours ||
      enrichment.fee ||
      enrichment.cuisine ||
      wheelchairLabel ||
      enrichment.website ||
      enrichment.phone,
  );
  const hasSummary = Boolean(enrichment.summary || enrichment.wikipediaUrl);

  if (!showImage && !hasSummary && !hasFacts) return null;

  const photoCredit = [enrichment.imageAttribution, enrichment.imageLicense]
    .filter(Boolean)
    .join(" · ");

  return (
    <div
      className="mt-2.5 pt-2.5 border-t border-divider flex flex-col gap-2 text-left"
      aria-label="Place information"
    >
      <div className="flex flex-col sm:flex-row gap-3 items-start min-w-0">
        {showImage && enrichment.imageUrl && (
          <figure className="m-0 shrink-0 w-full sm:w-28 flex flex-col gap-1">
            <img
              src={enrichment.imageUrl}
              alt={placeName}
              loading="lazy"
              decoding="async"
              referrerPolicy="no-referrer"
              onError={() => setFailedImageUrl(enrichment.imageUrl ?? null)}
              className="block w-full h-32 sm:h-24 rounded-field object-cover bg-surface-subtle border border-divider/60"
            />
            {photoCredit && (
              <figcaption className="text-[10.5px] leading-[1.3] text-text-secondary truncate">
                {enrichment.imageSourceUrl ? (
                  <a
                    href={enrichment.imageSourceUrl}
                    target="_blank"
                    rel="noopener noreferrer"
                    className="text-text-secondary underline decoration-divider underline-offset-2 hover:text-text-primary"
                    title={photoCredit}
                  >
                    {photoCredit}
                  </a>
                ) : (
                  <span title={photoCredit}>{photoCredit}</span>
                )}
              </figcaption>
            )}
          </figure>
        )}

        <div className="flex-1 min-w-0 flex flex-col gap-1.5">
          {hasSummary && (
            <p className="m-0 text-[12.5px] leading-[1.45] text-text-primary">
              {enrichment.summary && (
                <span className="line-clamp-3">{enrichment.summary}</span>
              )}
              {enrichment.wikipediaUrl && (
                <a
                  href={enrichment.wikipediaUrl}
                  target="_blank"
                  rel="noopener noreferrer"
                  className="inline-flex items-center gap-1 mt-1 text-[11.5px] font-medium text-text-secondary underline decoration-divider underline-offset-2 hover:text-text-primary"
                >
                  <LinkIcon size={12} />
                  <span>Read on Wikipedia</span>
                </a>
              )}
            </p>
          )}

          {hasFacts && (
            <div className="flex flex-wrap items-center gap-x-3 gap-y-1 text-[11.5px] leading-[1.35] text-text-secondary">
              {enrichment.openingHours && (
                <span className="inline-flex items-center gap-1" title={enrichment.openingHours}>
                  <ClockIcon size={12} />
                  <span className="truncate max-w-[260px]">{enrichment.openingHours}</span>
                </span>
              )}
              {enrichment.fee && <span>{enrichment.fee}</span>}
              {enrichment.cuisine && <span>{enrichment.cuisine}</span>}
              {wheelchairLabel && <span>{wheelchairLabel}</span>}
              {enrichment.website && (
                <a
                  href={enrichment.website}
                  target="_blank"
                  rel="noopener noreferrer"
                  className="inline-flex items-center gap-1 text-text-primary font-medium underline decoration-divider underline-offset-2 hover:opacity-80"
                >
                  <GlobeIcon size={12} />
                  <span>{formatHostLabel(enrichment.website)}</span>
                </a>
              )}
              {enrichment.phone && (
                <a
                  href={`tel:${enrichment.phone.replace(/\s+/g, "")}`}
                  className="text-text-secondary underline decoration-divider underline-offset-2 hover:text-text-primary tabular-nums"
                >
                  {enrichment.phone}
                </a>
              )}
            </div>
          )}
        </div>
      </div>
    </div>
  );
}
