export const settingsCardClass =
  "border border-solid border-divider rounded-surface bg-surface px-6 py-5.5 [@media_(max-width:_760px)]:p-4.5 " +
  "[@media_(max-width:_760px)]:rounded-[18px]";

export const settingsListCardClass =
  "border border-solid border-divider rounded-surface bg-surface px-6 py-0 [@media_(max-width:_760px)]:px-4 " +
  "[@media_(max-width:_760px)]:rounded-[18px]";

export const settingsCardHeadingClass =
  "m-0 text-[1.25rem] font-[650] tracking-[-0.036em] leading-[1.25] text-text-primary";

export const settingsCardDescriptionClass = "mx-0 mt-1 mb-0 text-[0.875rem] leading-[1.5] text-text-secondary";

export const settingsRowClass =
  "flex items-center gap-4 w-full min-h-19 px-0 py-[15px] border-0 bg-transparent text-inherit text-left " +
  "[@media_(max-width:_760px)]:gap-3 " +
  "[@media_(max-width:_760px)]:py-4 [@media_(max-width:_760px)]:flex-wrap";

export const settingsRowDescriptionClass =
  "block mx-0 mt-[3px] mb-0 text-[0.875rem] font-normal leading-[1.48] text-text-secondary wrap-anywhere";

export const settingsRowTitleClass =
  "block m-0 text-[1rem] font-[620] leading-[1.35] text-text-primary wrap-anywhere";

export const settingsSymbolClass =
  "grid place-items-center flex-none size-11 rounded-[50%] bg-surface-subtle text-text-primary " +
  "[@media_(max-width:_760px)]:size-9.5";

export const settingsChipClass =
  "inline-flex items-center gap-1.5 px-[11px] py-1 rounded-pill bg-surface-subtle text-text-primary text-[0.78rem] " +
  "font-[580] leading-[1.4] whitespace-nowrap";

export const settingsMutedChipClass =
  "inline-flex items-center gap-1.5 px-[11px] py-1 rounded-pill bg-surface-subtle text-text-secondary " +
  "text-[0.78rem] font-[580] leading-[1.4] whitespace-nowrap";

export const settingsSwitchTrackClass =
  "flex-none bg-text-secondary p-[3px] w-10.5 rounded-3xl after:block after:size-4.5 " +
  "after:bg-surface after:rounded-[50%] group-aria-checked/settings-switch:bg-action " +
  "transition-colors after:transition-transform after:duration-(--duration-base) after:ease-(--ease-out-quart) group-aria-checked/settings-switch:after:translate-x-full";
