import type { ExploreItem } from "../../lib/exploreModel";
import { exploreCategoryLabels, formatExploreDistance } from "../../lib/exploreModel";
import { Attribution } from "../maps/Attribution";
import { BookmarkIcon, ClockIcon, MapPinIcon } from "../Icons";

export function ExploreResultCard({
  item,
  index,
  selected,
  rainy,
  canEdit,
  busy,
  onDismiss,
  onSelect,
  onSave,
  onAdd,
}: {
  item: ExploreItem;
  index: number;
  selected: boolean;
  rainy: boolean;
  canEdit: boolean;
  busy: boolean;
  onDismiss: () => void;
  onSelect: () => void;
  onSave: () => void;
  onAdd: () => void;
}) {
  const placeName = item.location.name;
  const distance = item.distanceMeters == null ? "" : formatExploreDistance(item.distanceMeters);
  const detour = item.detourMeters == null ? "" : formatExploreDistance(item.detourMeters);

  return (
    <article
      id={`explore-item-${item.key}`}
      className="min-w-0 wrap-anywhere rounded-2xl border border-solid border-divider bg-surface p-3 md:p-4 [transition:border-color_150ms_ease,background-color_150ms_ease] data-[selected=true]:border-action data-[selected=true]:bg-surface-subtle"
      data-selected={selected || undefined}
    >
      <button
        type="button"
        className="group flex w-full min-w-0 items-start gap-3 border-0 bg-transparent p-0 text-left text-text-primary focus-visible:outline-2 focus-visible:outline-solid focus-visible:outline-action focus-visible:outline-offset-2"
        aria-label={`Show ${placeName} on map`}
        aria-pressed={selected}
        onClick={onSelect}
      >
        <span className="inline-flex size-8 flex-none items-center justify-center rounded-full bg-selected transition-colors group-hover:bg-action group-hover:text-on-action group-aria-pressed:bg-action group-aria-pressed:text-on-action text-[0.75rem] font-bold tabular-nums text-text-primary">
          {index + 1}
        </span>
        <span className="min-w-0 flex-1">
          <span className="flex flex-wrap items-center gap-x-2 gap-y-1">
            <strong className="min-w-0 text-base leading-5 font-semibold tracking-[-0.015em]">{placeName}</strong>
            <span className="rounded-pill border border-solid border-divider px-2 py-0.5 text-[0.6875rem] font-semibold text-text-secondary">
              {exploreCategoryLabels[item.category]}
            </span>
          </span>
          {item.location.address && (
            <span className="mt-0.5 block wrap-anywhere text-[0.8125rem] leading-5 text-text-secondary">
              {item.location.address}
            </span>
          )}
          <span className="mt-2 block text-[0.8125rem] leading-[1.45] text-text-primary">{item.reason}</span>
        </span>
      </button>

      {(distance || detour || item.hoursStatus || item.indoor || item.free) && (
        <div className="mt-2.5 flex flex-wrap items-center gap-x-2.5 gap-y-1 text-[0.75rem] font-medium text-text-secondary">
          {(distance || detour) && (
            <span className="inline-flex items-center gap-1">
              <MapPinIcon size={13} />
              {distance ? `${distance} away` : `${detour} extra`}
              {distance && detour ? ` · ${detour} detour` : ""}
            </span>
          )}
          {item.indoor && <span>Indoor</span>}
          {item.free && <span>Free</span>}
          {item.hoursStatus && (
            <span className={item.hoursStatus === "closed" ? "text-[color:var(--color-error)]" : "text-text-secondary"}>
              <ClockIcon size={13} className="mr-1 inline align-[-2px]" />
              {item.hoursStatus === "closed" ? "Reported closed" : "Reported open"}
            </span>
          )}
        </div>
      )}

      {item.foodTip && (
        <p className="mt-2 mb-0 rounded-xl bg-surface-subtle px-3 py-2 text-[0.8125rem] leading-[1.45] text-text-secondary">
          <strong className="mr-1 text-text-primary">Local food tip</strong>{item.foodTip}
        </p>
      )}
      {rainy && item.category === "outdoors" && (
        <p className="mt-2 mb-0 rounded-xl border border-solid border-divider px-3 py-2 text-[0.75rem] leading-[1.4] text-text-secondary">
          Rain is in the selected forecast. Check conditions before heading out.
        </p>
      )}
      {item.hoursStatus === "closed" && (
        <p className="mt-2 mb-0 text-[0.75rem] leading-[1.4] text-text-secondary">
          Hours can change. Confirm with the venue before making plans.
        </p>
      )}

      <div className="mt-3 flex flex-wrap items-center gap-1.5 text-[.8125rem] font-semibold">
        {!item.fallback && (
          <button type="button" className="press-feedback mr-auto min-h-12 rounded-pill border-0 bg-transparent px-1 text-text-secondary hover:text-text-primary hover:underline disabled:opacity-50" disabled={busy} onClick={onDismiss}>
            {item.dismissed ? "Restore" : "Dismiss"}
          </button>
        )}
        {canEdit && item.savedPlaceId ? (
          <span className="inline-flex min-h-12 items-center gap-1 rounded-pill bg-selected px-2.5 text-text-secondary">
            <BookmarkIcon size={14} /> Saved
          </span>
        ) : canEdit && !item.fallback ? (
          <button type="button" className="press-feedback inline-flex min-h-12 items-center gap-1 rounded-pill border border-solid border-divider bg-surface px-2.5 text-text-primary hover:bg-surface-subtle disabled:opacity-50" disabled={busy} onClick={onSave}>
            <BookmarkIcon size={14} /> Save
          </button>
        ) : null}
        {canEdit && (
          <button type="button" className="press-feedback min-h-12 rounded-pill border-0 bg-action px-3 text-on-action hover:bg-action-hover disabled:opacity-50" disabled={busy} onClick={onAdd}>
            Add to day
          </button>
        )}
      </div>
      {item.location.metadata?.attribution?.length ? (
        <div className="mt-2"><Attribution labels={item.location.metadata.attribution} /></div>
      ) : null}
    </article>
  );
}
