export const indexHeaderClass =
  "index-header relative z-20 flex flex-none items-center justify-between bg-canvas px-[max(var(--gutter),calc((100%_-_1100px)/2))] py-3 border-b [border-bottom-style:solid] border-b-divider md:py-4";

export const indexBrandClass =
  "flex items-center gap-2 text-[1.75rem] font-[750] tracking-[-.04em] no-underline text-inherit rounded-field";

export const containerClass =
  "w-full max-w-[var(--max-width)] mx-auto px-[var(--gutter)]";

export const pageTitleClass =
  "m-0 text-[clamp(1.625rem,3.2vw,2rem)] leading-[1.19] font-bold tracking-[-0.02em] text-text-primary wrap-anywhere";

export const mutedCopyClass = "m-0 text-[0.9375rem] leading-[1.5] text-text-secondary";

export const mutedInlineClass = "text-text-secondary font-normal";

export const metaTextClass = "m-0 text-[0.8125rem] leading-[1.38] text-text-secondary";

type ButtonVariant = "primary" | "secondary" | "danger" | "ghost-danger";

const btnBaseClass =
  "btn inline-flex items-center justify-center gap-2 rounded-pill border border-solid font-semibold leading-[1.43] " +
  "no-underline whitespace-nowrap " +
  "disabled:opacity-[0.55] disabled:cursor-not-allowed";

const btnVariantClasses: Record<ButtonVariant, string> = {
  primary:
    "btn-primary border-transparent bg-action text-on-action shadow-soft enabled:[&:hover]:bg-action-hover enabled:[&:active]:bg-action-active",
  secondary:
    "btn-secondary border-divider bg-surface text-text-primary enabled:[&:hover]:bg-surface-subtle",
  danger:
    "border-transparent bg-[var(--color-error)] text-white [[data-resolved-theme=dark]_&]:text-[#111111] enabled:[&:hover]:brightness-[0.94]",
  "ghost-danger":
    "bg-transparent text-[var(--color-error)] border-error-border enabled:[&:hover]:bg-error-surface",
};

export function btnClass(
  variant: ButtonVariant,
  options?: { compact?: boolean; full?: boolean; minHeight?: string; className?: string },
): string {
  const compact = options?.compact ?? false;
  const size = compact
    ? `${options?.minHeight ?? "min-h-9"} px-3.5 py-0 text-[0.84375rem]`
    : `${options?.minHeight ?? "min-h-12"} px-5 py-0 text-[0.875rem]`;
  return [btnBaseClass, size, options?.full ? "w-full" : "", btnVariantClasses[variant], options?.className ?? ""]
    .filter(Boolean)
    .join(" ");
}

export function btnLinkClass(options?: {
  textSize?: string;
  textColor?: string;
  className?: string;
}): string {
  return [
    "btn-link inline-flex items-center gap-1.5 min-h-9 px-2 py-0 border-0 rounded-field bg-transparent font-medium hover:bg-selected",
    options?.textSize ?? "text-[0.875rem]",
    options?.textColor ?? "text-action",
    options?.className ?? "",
  ]
    .filter(Boolean)
    .join(" ");
}

type PillVariant = "default" | "selected" | "sunset" | "category";

const pillVariantClasses: Record<PillVariant, string> = {
  default: "bg-surface-subtle text-text-secondary font-medium",
  selected: "bg-selected text-text-primary font-semibold",
  sunset: "bg-[var(--color-sunset-surface)] text-[var(--color-sunset-text)] font-semibold",
  category: "bg-surface-subtle text-text-primary font-semibold",
};

export function pillClass(variant: PillVariant = "default", className?: string): string {
  return [
    "pill inline-flex items-center gap-1.5 px-2.5 py-[3px] rounded-pill text-[0.8125rem] leading-[1.38]",
    pillVariantClasses[variant],
    className ?? "",
  ]
    .filter(Boolean)
    .join(" ");
}

type BannerVariant = "default" | "error" | "connection" | "info";

const bannerVariantClasses: Record<BannerVariant, string> = {
  default: "border-divider bg-surface",
  error: "bg-error-surface border-error-border text-[var(--color-error)]",
  connection:
    "bg-[var(--color-sunset-surface)] border-[var(--color-sunset)] text-[var(--color-sunset-text)]",
  info: "inline-banner--info bg-selected border-action text-text-primary",
};

export function inlineBannerClass(variant: BannerVariant = "default", className?: string): string {
  return [
    "inline-banner flex items-center gap-3 p-4 rounded-button border border-solid text-[0.9375rem] [&_svg]:shrink-0",
    bannerVariantClasses[variant],
    className ?? "",
  ]
    .filter(Boolean)
    .join(" ");
}

export const bannerBodyClass = "flex-1 min-w-0 flex flex-col gap-0.5";

export const conflictCardClass =
  "p-5 rounded-button bg-[var(--color-sunset-surface)] border border-solid border-[var(--color-sunset)] text-text-primary flex flex-col gap-4";
export const conflictCardHeaderClass =
  "flex items-start gap-3 [&_svg]:text-[var(--color-sunset-text)] [&_svg]:shrink-0 [&_svg]:mt-0.5";
export const conflictCardTitleClass = "m-0 mb-1 text-[1rem] font-semibold";
export const conflictCardCopyClass = "m-0 text-[0.9375rem] text-text-secondary";
export const conflictServerSummaryClass =
  "px-4 py-3 rounded-field bg-surface border border-solid border-divider";
export const conflictSummaryLabelClass =
  "m-0 mb-1 text-[0.75rem] font-semibold uppercase tracking-[0.04em] text-text-secondary";
export const conflictSummaryValueClass = "m-0 text-[0.9375rem]";
export const conflictSummaryNoteClass =
  "mt-1 mb-0 text-[0.875rem] text-text-secondary whitespace-pre-wrap";
export const conflictCardActionsClass = "flex flex-wrap gap-3";

export const dialogActionsClass = "flex items-center justify-end gap-2.5 flex-wrap";

export const formStackClass = "flex flex-col gap-4";
export const formSectionClass =
  "border border-solid border-divider rounded-button px-4 py-3.5 m-0 flex flex-col gap-3.5";
export const fieldClass = "flex flex-col gap-[5px] min-w-0";
export const fieldLabelRowClass = "flex items-center justify-between gap-2 min-h-6";
export const fieldLabelClass =
  "field-label text-[0.8125rem] leading-[1.35] tracking-[-0.005em] font-semibold text-text-primary";
export const requiredMarkClass = "text-danger";
export const fieldHintClass = "field-hint m-0 text-[0.78125rem] leading-[1.42] text-text-secondary";
export const fieldErrorClass = "m-0 text-[0.78125rem] leading-[1.4] font-medium text-danger";
export const fieldGrid2Class = "grid grid-cols-1 gap-4 min-[600px]:grid-cols-2";

const inputBaseClass =
  "input min-w-0 border border-solid border-divider bg-canvas text-text-primary " +
  "[transition:border-color_var(--transition-fast),background-color_var(--transition-fast),box-shadow_var(--transition-fast)] " +
  "placeholder:text-text-secondary enabled:[&:hover:not(:focus)]:border-[var(--color-field-border-hover)] " +
  "focus:outline-none focus:border-action focus:bg-surface focus:shadow-[var(--focus-ring)] " +
  "aria-[invalid=true]:border-danger aria-[invalid=true]:focus:border-danger aria-[invalid=true]:focus:shadow-[var(--focus-ring-danger)]";

export function inputClass(options?: {
  size?: "default" | "compact" | "xs";
  width?: string;
  minHeight?: string;
  padding?: string;
  className?: string;
}): string {
  const sz = options?.size ?? "default";
  const sizeStyles =
    sz === "xs"
      ? `${options?.width ?? "w-full"} ${options?.minHeight ?? "min-h-8"} ${options?.padding ?? "px-2 py-1"} rounded-lg text-[0.8125rem] leading-[1.35]`
      : sz === "compact"
        ? `${options?.width ?? "w-auto"} ${options?.minHeight ?? "min-h-[34px]"} ${options?.padding ?? "px-2.5 py-[5px]"} rounded-field text-[0.84375rem] leading-[1.45]`
        : `${options?.width ?? "w-full"} ${options?.minHeight ?? "min-h-[var(--field-height)]"} ${options?.padding ?? "px-[11px] py-[7px]"} rounded-field text-[0.875rem] leading-[1.45]`;

  return [inputBaseClass, sizeStyles, options?.className ?? ""].filter(Boolean).join(" ");
}

export const textareaClass =
  "w-full min-h-[84px] px-[11px] py-[9px] rounded-field border border-solid border-divider bg-canvas text-text-primary " +
  "text-[0.875rem] leading-[1.5] resize-y [transition:border-color_var(--transition-fast),background-color_var(--transition-fast),box-shadow_var(--transition-fast)] " +
  "placeholder:text-text-secondary enabled:[&:hover:not(:focus)]:border-[var(--color-field-border-hover)] " +
  "focus:outline-none focus:border-action focus:bg-surface focus:shadow-[var(--focus-ring)] " +
  "aria-[invalid=true]:border-danger aria-[invalid=true]:focus:border-danger aria-[invalid=true]:focus:shadow-[var(--focus-ring-danger)]";

export const categoryGridClass = "grid grid-cols-2 gap-2 min-[560px]:grid-cols-3";

export function categoryPillClass(selected: boolean): string {
  return (
    "inline-flex items-center justify-center gap-2 min-h-12 px-3 py-0 rounded-pill border border-solid text-text-primary " +
    "text-[0.875rem] [transition:background-color_var(--transition-fast),border-color_var(--transition-fast)] " +
    (selected ? "bg-selected border-action font-semibold" : "border-divider bg-canvas font-medium")
  );
}

export const momentBoxClass = "flex flex-col gap-3 px-4 py-3 rounded-field bg-surface-subtle";
export const momentBoxTopClass = "flex items-center justify-between gap-2 flex-wrap";
export const momentFieldsClass = "flex flex-col gap-3";

export const checkboxRowClass =
  "inline-flex items-center gap-2 min-h-9 text-[0.9375rem] font-semibold cursor-pointer " +
  "[&_input[type=checkbox]]:w-5 [&_input[type=checkbox]]:h-5 [&_input[type=checkbox]]:flex-none " +
  "[&_input[type=checkbox]]:appearance-none [&_input[type=checkbox]]:border [&_input[type=checkbox]]:border-solid " +
  "[&_input[type=checkbox]]:border-text-secondary [&_input[type=checkbox]]:rounded-[6px] " +
  "[&_input[type=checkbox]]:bg-surface [&_input[type=checkbox]]:cursor-pointer [&_input[type=checkbox]]:grid " +
  "[&_input[type=checkbox]]:place-items-center [&_input[type=checkbox]:checked]:border-action " +
  "[&_input[type=checkbox]:checked]:bg-action [&_input[type=checkbox]:checked]:after:content-[''] " +
  "[&_input[type=checkbox]:checked]:after:w-1.5 [&_input[type=checkbox]:checked]:after:h-[11px] " +
  "[&_input[type=checkbox]:checked]:after:border-solid [&_input[type=checkbox]:checked]:after:border-on-action " +
  "[&_input[type=checkbox]:checked]:after:[border-width:0_2px_2px_0] " +
  "[&_input[type=checkbox]:checked]:after:[transform:translateY(-1px)_rotate(45deg)] " +
  "forced-colors:[&_input[type=checkbox]]:appearance-auto forced-colors:[&_input[type=checkbox]:checked]:after:content-none";

export const subPanelClass =
  "pt-4 border-t [border-top-style:solid] border-t-divider flex flex-col gap-3";
export const subPanelTitleClass = "m-0 text-[0.875rem] font-semibold text-text-secondary";

export const segmentedClass = "grid grid-cols-2 gap-2";

export function segmentedBtnClass(selected: boolean): string {
  return (
    "min-h-12 rounded-field border border-solid text-[0.875rem] " +
    (selected ? "bg-selected border-action font-semibold" : "border-divider bg-canvas font-medium")
  );
}

export const emptyJournalCardClass =
  "mt-4 mx-auto mb-0 w-full max-w-[560px] px-6 py-10 rounded-surface bg-surface border border-solid border-divider shadow-soft text-center flex flex-col items-center gap-4";
export const emptyJournalIconClass = "rounded-[14px]";
export const emptyJournalTitleClass = "m-0 text-[1.5rem] leading-[1.25] font-bold text-text-primary";
export const emptyJournalCopyClass = "m-0 max-w-[420px] text-text-secondary";
