export const planDayDateClass =
  "min-w-0 flex-1 overflow-y-auto max-h-[15dvh] text-[1.375rem] font-[720] text-ellipsis whitespace-normal text-text-primary " +
  "tracking-[-.03em] m-0 leading-[1.2] wrap-anywhere [@container_(max-width:380px)]:text-[1.125rem]";

export const editDayClass =
  "plan-edit-day inline-flex size-10.5 items-center justify-center rounded-full border border-solid border-divider " +
  "bg-transparent text-text-secondary [&:hover:not(:disabled)]:bg-surface-subtle " +
  "[&:hover:not(:disabled)]:text-text-primary disabled:cursor-not-allowed disabled:opacity-35 " +
  "[@container_(max-width:380px)]:size-10";

export const planExplorePanelClass =
  "bg-surface text-text-primary overflow-auto pointer-events-auto [&_.explore-search]:flex " +
  "[&_.explore-search]:flex-wrap [&_.explore-search]:gap-1.5 [&_.explore-search_input]:flex-[1_1_100%] " +
  "plan-explore-panel p-0 max-h-none border-0 rounded-none shadow-none [&_.map-panel]:px-0 [&_.map-panel]:py-1 " +
  "[&_.map-panel]:border-0 [&_.map-panel]:bg-transparent [&_.map-panel-heading]:hidden";

export const planMapCreditsClass =
  "plan-map-credits absolute z-8 [inset:auto_0_0] min-h-[var(--plan-credits-height)] flex items-center justify-center " +
  "flex-wrap gap-[0_10px] px-2.5 py-[3px] text-text-secondary bg-surface text-center text-[.75rem] " +
  "[&_.map-attribution]:[font-size:inherit] [&_.map-attribution]:m-0 [@media_(max-width:_959px)]:text-[.6875rem]";

export const planCreditDisclosureClass =
  "[&>summary]:cursor-pointer [&>summary]:list-none [&>summary]:underline [&>summary::-webkit-details-marker]:hidden " +
  "[&_.map-style-credits]:absolute [&_.map-style-credits]:bottom-[calc(100%_+_6px)] [&_.map-style-credits]:right-4 " +
  "[&_.map-style-credits]:w-[max-content] [&_.map-style-credits]:max-w-[calc(100vw_-_32px)] " +
  "[&_.map-style-credits]:border [&_.map-style-credits]:border-solid [&_.map-style-credits]:border-divider " +
  "[&_.map-style-credits]:rounded-xl [&_.map-style-credits]:px-4 [&_.map-style-credits]:py-3 " +
  "[&_.map-style-credits]:bg-surface [&_.map-style-credits]:shadow-card";

export const planPanelLeftClass =
  "plan-panel--left border border-solid border-[var(--plan-floating-border)] rounded-[var(--plan-panel-radius)] " +
  "bg-[var(--plan-dense-bg)] backdrop-filter-[blur(var(--glass-blur))_saturate(120%)] shadow-card overflow-visible " +
  "[.plan-stage--island[data-map-open=false]_&]:border-divider " +
  "[.plan-stage--island[data-map-open=false]_&]:bg-surface " +
  "[.plan-stage--island[data-map-open=false]_&]:backdrop-filter-none";

export const planCollapseBtnClass =
  "plan-collapse-btn inline-flex h-10 w-10 flex-none items-center justify-center rounded-[50%] text-text-secondary " +
  "bg-surface border border-solid border-divider " +
  "[transition:background-color_var(--transition-fast),color_var(--transition-fast)] absolute top-10 right-[-17px] " +
  "z-9 shadow-soft [&:hover]:text-text-primary [&:hover]:bg-surface-subtle";

export const planMapFooterClass =
  "plan-map-footer @container pointer-events-none absolute left-[var(--map-inset-left,12px)] z-4 flex flex-col " +
  "items-center gap-2 [transition:right_var(--transition-base)]";

export const planDockToastClass =
  "plan-dock-toast pointer-events-auto inline-flex max-w-[min(520px,100%)] items-center gap-2.5 rounded-[14px] px-4.5 " +
  "py-[11px] text-[0.875rem] font-[520] text-white shadow-dialog bg-[#161616] " +
  "[[data-resolved-theme=dark]_&]:text-[#111111] [[data-resolved-theme=dark]_&]:bg-[#f5f5f5]";

export const planDockToastUndoClass =
  "ml-2.5 px-1 py-0.5 font-[650] text-inherit underline-offset-3 bg-transparent border-0 underline " +
  "disabled:cursor-not-allowed disabled:opacity-50";

export const planMapSummaryPillClass =
  "plan-map-summary-pill pointer-events-auto inline-flex min-h-10 items-center gap-2 rounded-pill px-4 py-1.5 " +
  "leading-snug text-balance [&>svg]:shrink-0 " +
  "text-[0.84375rem] font-semibold text-text-primary shadow-card bg-surface border border-solid border-divider " +
  "[@media_(max-width:_959px)]:max-w-full";
