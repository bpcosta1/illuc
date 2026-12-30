export const planPaneHeaderClass =
  "plan-pane-fixed-header relative z-3 flex-none px-5.5 pt-5 pb-3.5 border-b [border-bottom-style:solid] " +
  "border-b-[color-mix(in_srgb,var(--color-divider)_72%,transparent)] [background:inherit] " +
  "min-[960px]:[.plan-stage--island[data-map-open=false]_&]:px-6 " +
  "min-[960px]:[.plan-stage--island[data-map-open=false]_&]:pt-5 " +
  "[@media_(max-width:_959px)]:px-4 [@media_(max-width:_959px)]:pt-3 [@media_(max-width:_959px)]:pb-2.5 [@media(max-height:480px)]:py-1.5";

export const planReadingClass =
  "plan-reading block flex-1 min-h-0 overflow-y-auto overflow-x-hidden overscroll-y-contain " +
  "min-[960px]:rounded-[0_0_var(--plan-panel-radius)_var(--plan-panel-radius)] px-5.5 pt-4.5 pb-6 " +
  "min-[960px]:[.plan-stage--island[data-map-open=false]_&]:px-6 " +
  "min-[960px]:[.plan-stage--island[data-map-open=false]_&]:pt-4.5 " +
  "min-[960px]:[.plan-stage--island[data-map-open=false]_&]:pb-6 " +
  "[@media_(max-width:_959px)]:px-4 [@media_(max-width:_959px)]:py-3";
