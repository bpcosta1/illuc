import type { DayWeather } from "../../api/types";
import {
  describeWeatherCode,
  formatTemperature,
  shouldShowWeatherLocation,
  type ResolvedTemperatureUnit,
} from "../../lib/weather";
import { WeatherConditionIcon } from "../Icons";

interface DayWeatherPillProps {
  weather: DayWeather;
  destinationName?: string | null;
  unit: ResolvedTemperatureUnit;
  onOpen: () => void;
}

const forecastPillClass =
  "press-feedback inline-flex items-center gap-1.5 min-h-8 pointer-coarse:min-h-11 max-w-full px-2.5 py-0.5 rounded-pill border border-solid " +
  "border-divider bg-surface-subtle text-text-primary text-[0.78125rem] font-[580] leading-[1.3] " +
  "tabular-nums " +
  "hover:bg-selected focus-visible:outline-2 focus-visible:outline-solid focus-visible:outline-action focus-visible:outline-offset-2";

const typicalPillClass =
  "press-feedback inline-flex items-center gap-1.5 min-h-8 pointer-coarse:min-h-11 max-w-full px-2.5 py-0.5 rounded-pill border border-solid " +
  "border-divider bg-transparent text-text-secondary text-[0.78125rem] font-medium leading-[1.3] " +
  "tabular-nums " +
  "hover:bg-surface-subtle hover:text-text-primary focus-visible:outline-2 focus-visible:outline-solid focus-visible:outline-action focus-visible:outline-offset-2";

export function DayWeatherPill({
  weather,
  destinationName,
  unit,
  onOpen,
}: DayWeatherPillProps) {
  const condition = describeWeatherCode(weather.weatherCode);
  const showLocation = shouldShowWeatherLocation(weather, destinationName);
  const minTemp = formatTemperature(weather.tempMinC, unit);
  const maxTemp = formatTemperature(weather.tempMaxC, unit);
  const precipPct = weather.precipitationProbabilityPct;
  const showPrecip = precipPct != null && precipPct >= 20;

  if (weather.kind === "typical") {
    const ariaParts = [
      `Typical weather${showLocation ? ` for ${weather.locationLabel}` : ""}: ${condition.label}, ${minTemp} to ${maxTemp}`,
      showPrecip ? `${precipPct}% chance of precipitation` : null,
      "Open weather details",
    ].filter(Boolean);

    return (
      <button
        type="button"
        className={typicalPillClass}
        aria-label={ariaParts.join(". ")}
        onClick={onOpen}
      >
        <WeatherConditionIcon icon={condition.icon} size={14} className="flex-none" />
        <span className="inline-flex flex-wrap items-center min-w-0">
          {showLocation && (
            <>
              <span className="truncate max-w-[14ch]">{weather.locationLabel}</span>
              <span className="whitespace-pre"> · </span>
            </>
          )}
          <span>Typical · {minTemp}-{maxTemp}</span>
        </span>
      </button>
    );
  }

  const ariaParts = [
    `Forecast${showLocation ? ` for ${weather.locationLabel}` : ""}: ${condition.label}, high ${maxTemp}, low ${minTemp}`,
    showPrecip ? `${precipPct}% chance of precipitation` : null,
    "Open weather details",
  ].filter(Boolean);

  return (
    <button
      type="button"
      className={forecastPillClass}
      aria-label={ariaParts.join(". ")}
      onClick={onOpen}
    >
      <WeatherConditionIcon icon={condition.icon} size={14} className="flex-none" />
      <span className="inline-flex flex-wrap items-center min-w-0">
        {showLocation && (
          <>
            <span className="truncate max-w-[14ch]">{weather.locationLabel}</span>
            <span className="whitespace-pre-wrap text-text-secondary"> · </span>
          </>
        )}
        <span>{maxTemp} / {minTemp}</span>
        {showPrecip && (
          <span className="whitespace-pre-wrap text-text-secondary font-medium">
            {` · ${precipPct}%`}
          </span>
        )}
      </span>
    </button>
  );
}
