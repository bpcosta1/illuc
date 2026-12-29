export const secondaryButtonClass =
  "inline-flex items-center justify-center gap-2 rounded-pill border border-solid border-divider bg-surface py-0 leading-[1.43] font-semibold text-text-primary no-underline whitespace-nowrap [transition:background-color_var(--transition-fast),border-color_var(--transition-fast),color_var(--transition-fast),box-shadow_var(--transition-fast)] [&:hover:not(:disabled)]:bg-surface-subtle disabled:cursor-not-allowed disabled:opacity-55";

export const bookingBadgeClass = "inline-flex items-center gap-1 px-2 py-px rounded-pill border border-solid border-divider bg-surface text-text-secondary text-[0.75rem] font-semibold";

export const bookingPillActionClass = "inline-flex items-center justify-center gap-1.5 min-h-10 rounded-pill border border-solid border-divider bg-surface px-3.5 py-0 text-[0.875rem] font-semibold text-text-primary no-underline whitespace-nowrap [transition:background-color_var(--transition-fast),border-color_var(--transition-fast)] [&:hover:not(:disabled)]:border-action [&:hover:not(:disabled)]:bg-surface-subtle disabled:opacity-45 disabled:cursor-not-allowed";
export const ticketListClass = "m-0 flex list-none flex-col gap-3 p-0";

const noticeLayoutClass =
  "flex flex-wrap items-center justify-between gap-3 rounded-field border border-solid px-4 py-3 text-[0.875rem] leading-[1.45] text-text-primary";

export const noticeClass = `${noticeLayoutClass} border-divider bg-surface-subtle`;
export const noticeErrorClass = `${noticeLayoutClass} border-error-border bg-error-surface`;
export const noticeLeadClass = "flex min-w-0 flex-1 items-center gap-2";
