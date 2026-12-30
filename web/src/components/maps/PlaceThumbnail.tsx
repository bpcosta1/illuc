import { useState, type ReactNode } from "react";
import { HeartIcon } from "../Icons";

interface PlaceThumbnailProps {
  src?: string;
  alt: string;
  online?: boolean;
  size?: "sm" | "md" | "lg";
  showHeartBadge?: boolean;
  fallback?: ReactNode;
  className?: string;
}

const SIZE_CLASSES: Record<NonNullable<PlaceThumbnailProps["size"]>, string> = {
  sm: "w-14 h-14 rounded-[13px]",
  md: "w-16 h-16 rounded-[13px]",
  lg: "w-[72px] h-[72px] rounded-[14px]",
};

export function PlaceThumbnail({
  src,
  alt,
  online = true,
  size = "md",
  showHeartBadge = false,
  fallback = null,
  className = "",
}: PlaceThumbnailProps) {
  const [failedSrc, setFailedSrc] = useState<string | null>(null);

  if (!online || !src || failedSrc === src) {
    return <>{fallback}</>;
  }

  return (
    <span
      className={`place-thumb relative inline-block shrink-0 ${SIZE_CLASSES[size]} ${className}`}
    >
      <span className="block w-full h-full overflow-hidden rounded-[inherit] bg-surface-subtle ring-1 ring-inset ring-divider/70">
        <img
          src={src}
          alt={alt}
          loading="lazy"
          decoding="async"
          referrerPolicy="no-referrer"
          onError={() => setFailedSrc(src)}
          className="[.saved-split-row:hover_&]:scale-[1.04] [.plan-panel-scroll.plan-reading:not([data-dragging])_.plan-stop-row:hover_&]:scale-[1.04] block w-full h-full object-cover transition-transform duration-200 ease-out motion-reduce:transition-none"
        />
      </span>
      {showHeartBadge && (
        <span
          className="absolute -bottom-1 -right-1 grid place-items-center w-[19px] h-[19px] rounded-full bg-[#be123c] text-white border-[1.75px] border-surface shadow-[0_1px_4px_rgba(15,15,15,0.28)]"
          aria-hidden="true"
        >
          <HeartIcon size={10} filled />
        </span>
      )}
    </span>
  );
}
