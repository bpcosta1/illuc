import { useTheme } from "../lib/theme";
import { ContrastIcon, MoonIcon, SunIcon } from "./Icons";

interface ThemeButtonProps {
  surface?: "glass" | "solid";
  showLabel?: boolean;
}

export function ThemeButton({ surface = "glass", showLabel = false }: ThemeButtonProps) {
  const { preference, cycleTheme } = useTheme();

  const label =
    preference === "system" ? "Auto theme" : preference === "dark" ? "Dark theme" : "Light theme";
  const nextLabel =
    preference === "system"
      ? "Switch to light theme"
      : preference === "light"
        ? "Switch to dark theme"
        : "Switch to system theme";

  const Icon = preference === "light" ? SunIcon : preference === "dark" ? MoonIcon : ContrastIcon;

  return (
    <button
      type="button"
      className={surface === "glass" ? "glass-control glass-btn" : "btn btn-secondary"}
      onClick={cycleTheme}
      aria-label={`${label}. ${nextLabel}`}
      title={`${label} - click to switch`}
    >
      <Icon size={18} />
      {showLabel && <span>{preference === "system" ? "Auto" : preference === "dark" ? "Dark" : "Light"}</span>}
    </button>
  );
}
