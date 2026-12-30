export const signinLayoutClass = "min-h-dvh flex flex-col min-[960px]:flex-row";

export const signinArtworkPaneClass =
  "relative min-h-[clamp(160px,24svh,240px)] overflow-hidden flex flex-col justify-between p-4 " +
  "min-[960px]:flex-[1.15] min-[960px]:min-h-screen min-[960px]:p-8";

export const signinArtworkImgClass =
  "absolute inset-0 w-full h-full object-cover object-[center_42%]";

export const artworkScrimSigninClass =
  "absolute inset-0 pointer-events-none " +
  "[background:linear-gradient(to_bottom,rgba(15,15,15,0.14)_0%,rgba(15,15,15,0.15)_35%,rgba(15,15,15,0.76)_100%)]";

export const artworkTopbarClass =
  "relative z-2 flex items-center justify-between gap-3";

export const brandPillClass =
  "inline-flex items-center gap-2 min-h-12 pl-3 pr-4 py-0 rounded-pill " +
  "bg-[var(--color-glass-bg)] text-[var(--color-glass-text)] border border-solid border-[var(--color-glass-border)] " +
  "[backdrop-filter:blur(var(--glass-blur))_saturate(var(--glass-saturation))] shadow-glass " +
  "[transition:background-color_var(--transition-fast),transform_var(--transition-fast)] " +
  "supports-[not_(backdrop-filter:_blur(1px))]:bg-surface supports-[not_(backdrop-filter:_blur(1px))]:border-divider " +
  "[@media_(prefers-reduced-transparency:reduce)]:bg-surface [@media_(prefers-reduced-transparency:reduce)]:border-divider " +
  "[@media_(prefers-reduced-transparency:reduce)]:[backdrop-filter:none] no-underline text-inherit";

export const brandIconClass = "rounded-lg shrink-0";
export const brandWordmarkClass = "text-[1.125rem] font-bold tracking-[-0.03em] leading-none";

export const signinArtworkCaptionClass =
  "relative z-2 max-w-[440px] mt-5 text-white min-[960px]:mb-4";
export const signinKickerClass =
  "m-0 mb-1 text-[0.8125rem] font-semibold tracking-[0.04em] uppercase text-[#ececec]";
export const signinTaglineClass =
  "m-0 text-balance text-base leading-[1.4] font-semibold [text-shadow:0_1px_10px_rgba(15,15,15,0.35)] min-[960px]:text-[1.375rem]";

export const signinFormPaneClass =
  "flex-1 flex min-w-0 items-start justify-center pt-8 px-[var(--gutter)] pb-10 min-[960px]:items-center min-[960px]:flex-[0.85] min-[960px]:p-10";
export const signinCardClass =
  "w-full min-w-0 max-w-[440px] flex flex-col gap-6 wrap-anywhere sm:p-8 sm:rounded-surface sm:bg-surface sm:shadow-card [&_.input]:min-h-12 [&_.input]:text-base [&_.btn]:whitespace-normal";
export const signinCardBrandClass = "flex items-center gap-4";
export const signinCardIconClass = "hidden sm:block rounded-field shrink-0";

export const passwordFieldClass = "relative flex items-center";
export const passwordToggleBtnClass =
  "absolute right-0 inline-flex items-center justify-center size-12 p-0 border-0 rounded-[10px] bg-transparent " +
  "text-text-secondary [transition:background-color_var(--transition-fast),color_var(--transition-fast)] " +
  "hover:bg-surface-subtle hover:text-text-primary";

export const optionalDeviceFieldClass =
  "grid gap-2 -my-2 [&_>_summary]:w-fit [&_>_summary]:py-3 [&_>_summary]:rounded-lg [&_>_summary]:transition-colors [&_>_summary:hover]:text-text-primary [&_input]:my-1.5 [&_>_summary]:text-text-secondary [&_>_summary]:text-[0.875rem] " +
  "[&_>_summary]:font-semibold [&_>_summary]:cursor-pointer [&_>_summary:focus-visible]:outline-3 " +
  "[&_>_summary:focus-visible]:[outline-style:solid] [&_>_summary:focus-visible]:outline-action " +
  "[&_>_summary:focus-visible]:outline-offset-3";
