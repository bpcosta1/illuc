export const mapGlassOverlayClass =
  "text-text-primary bg-surface border border-solid border-divider shadow-glass " +
  "[@supports((backdrop-filter:blur(16px))_or_(-webkit-backdrop-filter:blur(16px)))]:bg-[var(--color-glass-bg)] " +
  "[@supports((backdrop-filter:blur(16px))_or_(-webkit-backdrop-filter:blur(16px)))]:border-[var(--color-glass-border)] " +
  "[@supports((backdrop-filter:blur(16px))_or_(-webkit-backdrop-filter:blur(16px)))]:[backdrop-filter:blur(var(--glass-blur))_saturate(var(--glass-saturation))] " +
  "[@media(prefers-reduced-transparency:reduce)]:bg-surface " +
  "[@media(prefers-reduced-transparency:reduce)]:border-divider " +
  "[@media(prefers-reduced-transparency:reduce)]:[backdrop-filter:none]";

export const mapSegmentsClass =
  "flex items-stretch gap-1 rounded-[14px] p-[3px] bg-surface-subtle max-w-full " +
  "[&_button]:min-h-10 pointer-coarse:[&_button]:min-h-12 [&_button]:min-w-0 [&_button]:px-[11px] [&_button]:py-1 " +
  "[&_button]:border [&_button]:border-solid [&_button]:border-transparent [&_button]:rounded-[11px] " +
  "[&_button]:bg-transparent [&_button]:text-text-secondary [&_button]:font-[inherit] [&_button]:text-[0.875rem] " +
  "[&_button]:font-[650] [&_button]:cursor-pointer [&_button:hover]:text-text-primary " +
  "[&_button[aria-pressed=true]]:bg-surface [&_button[aria-pressed=true]]:text-action " +
  "[&_button[aria-pressed=true]]:border-divider [&_button[aria-pressed=true]]:shadow-soft";

export const placeResultsClass =
  "place-results list-none p-0 m-0 min-w-0 max-h-none overflow-visible " +
  "[&_li]:border-b [&_li]:[border-bottom-style:solid] [&_li]:border-b-divider [&_li]:px-0.5 [&_li]:py-1.5 " +
  "[&_li]:wrap-anywhere [&_li:last-child]:border-b-0 [&_.map-attribution]:px-2 [&_.map-attribution]:py-0";

export const placeResultBaseClass =
  "w-full min-h-11 border-0 bg-transparent text-text-primary font-[inherit] text-left cursor-pointer " +
  "hover:bg-surface-subtle focus-visible:bg-surface-subtle [&_span]:text-text-secondary [&_span]:text-[0.8125rem] " +
  "[&_strong]:block [&_strong]:text-[.96rem] [&_strong]:text-text-primary [&_strong]:mb-[3px] " +
  "[&[aria-selected=true]]:bg-selected rounded-xl p-3.5";
