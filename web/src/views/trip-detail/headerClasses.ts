export const floatingSurfaceClasses =
  "min-[960px]:pointer-events-auto min-[960px]:min-h-[66px] min-[960px]:rounded-pill min-[960px]:border min-[960px]:border-solid min-[960px]:border-[var(--plan-floating-border)] min-[960px]:bg-[var(--plan-floating-bg)] min-[960px]:shadow-glass min-[960px]:[backdrop-filter:blur(var(--glass-blur))_saturate(120%)]";

export function headerIconClasses(floating: boolean) {
  return `trip-header-icon-btn inline-flex size-12 cursor-pointer items-center justify-center rounded-full border border-solid text-text-primary ${
    floating
      ? "border-transparent bg-surface-subtle [&:hover]:bg-selected aria-expanded:bg-selected [@media(max-width:959px)]:size-11"
      : "border-divider bg-surface [&:hover]:bg-surface-subtle aria-expanded:bg-surface-subtle"
  }`;
}
