export const stopActionsMenuClass =
  "stop-actions-menu relative [&>summary]:list-none [&>summary]:cursor-pointer [&>summary::-webkit-details-marker]:hidden";

export const stopActionsPopoverClass =
  "stop-actions-popover absolute z-20 top-[calc(100%+4px)] right-0 m-0 grid w-[min(260px,calc(100vw_-_24px))] overflow-auto overscroll-contain text-[.875rem] font-medium text-text-primary p-[5px] border border-solid " +
  "border-divider rounded-xl bg-surface shadow-dialog [&_button]:flex [&_button]:items-center [&_button]:gap-2 " +
  "[&_button]:min-h-10 [&_button]:px-[9px] [&_button]:py-0 [&_button]:border-0 [&_button]:rounded-lg " +
  "[&_button]:bg-transparent [&_button]:text-text-primary [&_button]:text-left [&_button]:cursor-pointer " +
  "[&_button:hover:not(:disabled)]:bg-surface-subtle [&_button:focus-visible]:bg-surface-subtle " +
  "[&_button:disabled]:opacity-45 [&_button:disabled]:cursor-not-allowed " +
  "max-h-[min(420px,72dvh)] pointer-coarse:[&_button]:min-h-12 pointer-coarse:[&_a]:min-h-12 " +
  "[.stop-actions-menu[data-open-above]_&]:[inset:auto_0_calc(100%_+_4px)_auto]";

export const stopActionsLinkClass =
  "[.stop-actions-popover_&]:flex [.stop-actions-popover_&]:items-center [.stop-actions-popover_&]:gap-2 " +
  "[.stop-actions-popover_&]:min-h-10 [.stop-actions-popover_&]:px-[9px] [.stop-actions-popover_&]:py-0 " +
  "[.stop-actions-popover_&]:rounded-lg [.stop-actions-popover_&]:text-text-primary " +
  "[.stop-actions-popover_&]:no-underline [.stop-actions-popover_&]:[font-size:inherit] " +
  "[.stop-actions-popover_&:hover]:bg-surface-subtle [.stop-actions-popover_&:focus-visible]:bg-surface-subtle";

export const stopActionsDangerClass = "stop-actions-danger text-danger! mt-1 [box-shadow:0_-1px_var(--color-divider)]";
