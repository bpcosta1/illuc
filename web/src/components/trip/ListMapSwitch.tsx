import type { PhoneWorkspaceView } from "../../lib/tripWorkspaceNav";
import { ListIcon, MapIcon } from "../Icons";

interface ListMapSwitchProps {
  view: PhoneWorkspaceView;
  onChange: (view: PhoneWorkspaceView) => void;
  label?: string;
}

export function ListMapSwitch({ view, onChange, label = "Switch between list and map" }: ListMapSwitchProps) {
  return (
    <div
      role="group"
      aria-label={label}
      className="plan-mobile-bar pointer-events-auto grid grid-cols-2 rounded-pill border border-solid border-(--plan-floating-border) bg-(--plan-floating-bg) p-1 shadow-glass backdrop-filter-[blur(var(--glass-blur))_saturate(var(--glass-saturation))]"
    >
      <span
        aria-hidden="true"
        className={`col-start-1 row-start-1 rounded-pill bg-action shadow-soft motion-safe:transition-transform motion-safe:duration-(--duration-base) motion-safe:ease-(--ease-out-quart) ${view === "map" ? "translate-x-full" : ""}`}
      />
      {(["list", "map"] as const).map((value) => (
        <button
          key={value}
          type="button"
          className="relative row-start-1 flex min-h-12 min-w-22 items-center justify-center gap-2 rounded-pill border-0 bg-transparent px-3 text-sm font-semibold text-text-secondary transition-colors aria-pressed:text-on-action aria-[pressed=false]:hover:text-text-primary first-of-type:col-start-1 last-of-type:col-start-2"
          aria-pressed={view === value}
          onClick={() => onChange(value)}
        >
          {value === "list" ? <ListIcon size={18} /> : <MapIcon size={18} />}
          {value === "list" ? "List" : "Map"}
        </button>
      ))}
    </div>
  );
}
