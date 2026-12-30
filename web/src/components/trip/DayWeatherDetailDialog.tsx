import type { DayWeather } from "../../api/types";
import { formatLocalDateLong } from "../../lib/dates";
import {
  describeWeatherCode,
  formatPrecipitationMm,
  formatTemperature,
  formatUvIndex,
  formatWeatherFreshness,
  formatWindSpeed,
  type ResolvedTemperatureUnit,
} from "../../lib/weather";
import {
  DropletIcon,
  SunIcon,
  SunriseIcon,
  SunsetIcon,
  WeatherConditionIcon,
  WindIcon,
} from "../Icons";
import { Modal } from "../Modal";

interface DayWeatherDetailDialogProps {
  dayWeather: DayWeather;
  fetchedAt: string;
  attribution: readonly string[];
  unit: ResolvedTemperatureUnit;
  onClose: () => void;
}

const statCardClass =
  "flex flex-col gap-1 rounded-xl border border-solid border-divider bg-canvas px-3 py-2.5 min-w-0";

export function DayWeatherDetailDialog({
  dayWeather,
  fetchedAt,
  attribution,
  unit,
  onClose,
}: DayWeatherDetailDialogProps) {
  const condition = describeWeatherCode(dayWeather.weatherCode);
  const maxTemp = formatTemperature(dayWeather.tempMaxC, unit);
  const minTemp = formatTemperature(dayWeather.tempMinC, unit);
  const freshness = formatWeatherFreshness(fetchedAt);

  const hasPrecip =
    dayWeather.precipitationProbabilityPct != null ||
    dayWeather.precipitationMm != null;
  const precipText = [
    dayWeather.precipitationProbabilityPct != null
      ? `${dayWeather.precipitationProbabilityPct}%`
      : null,
    dayWeather.precipitationMm != null
      ? formatPrecipitationMm(dayWeather.precipitationMm)
      : null,
  ]
    .filter(Boolean)
    .join(" · ");

  const hasWind = dayWeather.windSpeedMaxKmh != null;
  const hasUv = dayWeather.uvIndexMax != null;
  const hasSunrise = Boolean(dayWeather.sunrise);
  const hasSunset = Boolean(dayWeather.sunset);
  const hasStats = hasPrecip || hasWind || hasUv || hasSunrise || hasSunset;
  const hourly =
    dayWeather.kind === "forecast" && dayWeather.hourly?.length
      ? dayWeather.hourly
      : null;

  return (
    <Modal
      title={formatLocalDateLong(dayWeather.date)}
      subtitle={dayWeather.locationLabel}
      size="medium"
      onClose={onClose}
      footer={
        <div className="flex flex-col gap-1 text-[0.75rem] leading-[1.4] text-text-secondary">
          {freshness && <span className="tabular-nums">{freshness}</span>}
          {attribution.length > 0 && (
            <div className="flex flex-wrap gap-x-2 gap-y-0.5">
              {attribution.map((credit, index) => (
                <span key={`${credit}-${index}`}>{credit}</span>
              ))}
            </div>
          )}
        </div>
      }
    >
      <div className="flex flex-col gap-4">
        <div className="flex items-center justify-between gap-4 flex-wrap">
          <div className="flex items-center gap-3 min-w-0">
            <span
              className="grid size-12 flex-none place-items-center rounded-2xl border border-solid border-divider bg-surface-subtle text-text-primary"
              aria-hidden="true"
            >
              <WeatherConditionIcon icon={condition.icon} size={24} />
            </span>
            <div className="flex flex-col gap-1 min-w-0">
              <div className="flex flex-wrap items-center gap-2">
                <span className="text-[1.0625rem] font-semibold tracking-[-0.02em] text-text-primary">
                  {condition.label}
                </span>
                {dayWeather.kind === "typical" && (
                  <span className="inline-flex items-center rounded-pill border border-solid border-divider bg-surface-subtle px-2 py-0.5 text-[0.75rem] font-medium text-text-secondary">
                    Typical weather
                  </span>
                )}
              </div>
              {dayWeather.timeZone && (
                <span className="text-[0.78125rem] text-text-secondary">
                  Local time ({dayWeather.timeZone})
                </span>
              )}
            </div>
          </div>

          <div className="flex items-baseline gap-3 tabular-nums">
            <div className="flex flex-col items-end">
              <span className="text-[0.75rem] font-medium text-text-secondary">High</span>
              <span className="text-[1.5rem] font-bold leading-none tracking-[-0.03em] text-text-primary">
                {maxTemp}
              </span>
            </div>
            <div className="flex flex-col items-end">
              <span className="text-[0.75rem] font-medium text-text-secondary">Low</span>
              <span className="text-[1.5rem] font-semibold leading-none tracking-[-0.03em] text-text-secondary">
                {minTemp}
              </span>
            </div>
          </div>
        </div>

        {dayWeather.kind === "typical" && (
          <p className="m-0 rounded-xl border border-solid border-divider bg-surface-subtle px-3.5 py-2.5 text-[0.8125rem] leading-[1.45] text-text-secondary">
            {dayWeather.sampleYears != null
              ? `Based on ${dayWeather.sampleYears}-year historical average for this time of year. Live forecast becomes available within 16 days.`
              : "Based on historical climate average for this time of year. Live forecast becomes available within 16 days."}
          </p>
        )}

        {hasStats && (
          <div className="grid grid-cols-2 gap-2.5 min-[500px]:grid-cols-3">
            {hasPrecip && (
              <div className={statCardClass}>
                <span className="inline-flex items-center gap-1.5 text-[0.75rem] font-medium text-text-secondary">
                  <DropletIcon size={14} />
                  <span>Precipitation</span>
                </span>
                <strong className="text-[0.9375rem] font-semibold text-text-primary tabular-nums">
                  {precipText}
                </strong>
              </div>
            )}

            {hasWind && dayWeather.windSpeedMaxKmh != null && (
              <div className={statCardClass}>
                <span className="inline-flex items-center gap-1.5 text-[0.75rem] font-medium text-text-secondary">
                  <WindIcon size={14} />
                  <span>Wind max</span>
                </span>
                <strong className="text-[0.9375rem] font-semibold text-text-primary tabular-nums">
                  {formatWindSpeed(dayWeather.windSpeedMaxKmh, unit)}
                </strong>
              </div>
            )}

            {hasUv && dayWeather.uvIndexMax != null && (
              <div className={statCardClass}>
                <span className="inline-flex items-center gap-1.5 text-[0.75rem] font-medium text-text-secondary">
                  <SunIcon size={14} />
                  <span>UV index max</span>
                </span>
                <strong className="text-[0.9375rem] font-semibold text-text-primary tabular-nums">
                  {formatUvIndex(dayWeather.uvIndexMax)}
                </strong>
              </div>
            )}

            {hasSunrise && (
              <div className={statCardClass}>
                <span className="inline-flex items-center gap-1.5 text-[0.75rem] font-medium text-text-secondary">
                  <SunriseIcon size={14} />
                  <span>Sunrise</span>
                </span>
                <strong className="text-[0.9375rem] font-semibold text-text-primary tabular-nums">
                  {dayWeather.sunrise}
                </strong>
              </div>
            )}

            {hasSunset && (
              <div className={statCardClass}>
                <span className="inline-flex items-center gap-1.5 text-[0.75rem] font-medium text-text-secondary">
                  <SunsetIcon size={14} />
                  <span>Sunset</span>
                </span>
                <strong className="text-[0.9375rem] font-semibold text-text-primary tabular-nums">
                  {dayWeather.sunset}
                </strong>
              </div>
            )}
          </div>
        )}

        {hourly && (
          <section className="flex flex-col gap-2" aria-label="Hourly forecast">
            <h3 className="m-0 text-[0.8125rem] font-semibold tracking-[-0.01em] text-text-secondary">
              Hourly breakdown
            </h3>
            <div
              className="flex gap-2 overflow-x-auto pb-1.5 [scrollbar-width:thin] [overscroll-behavior-x:contain] focus-visible:outline-2 focus-visible:outline-solid focus-visible:outline-action focus-visible:outline-offset-2 rounded-xl"
              tabIndex={0}
              role="region"
              aria-label="Hourly temperatures and conditions"
            >
              {hourly.map((point) => {
                const pointCondition = describeWeatherCode(point.weatherCode);
                const pointPrecip = point.precipitationProbabilityPct;
                return (
                  <div
                    key={point.time}
                    className="flex-none min-w-[64px] flex flex-col items-center gap-1.5 rounded-xl border border-solid border-divider bg-canvas px-2.5 py-2.5 text-center tabular-nums"
                  >
                    <span className="text-[0.75rem] font-medium text-text-secondary">
                      {point.time}
                    </span>
                    <span
                      className="text-text-primary"
                      title={pointCondition.label}
                      aria-label={pointCondition.label}
                    >
                      <WeatherConditionIcon icon={pointCondition.icon} size={18} />
                    </span>
                    <strong className="text-[0.875rem] font-semibold text-text-primary">
                      {formatTemperature(point.temperatureC, unit)}
                    </strong>
                    {pointPrecip != null && pointPrecip >= 20 && (
                      <span className="inline-flex items-center gap-0.5 text-[0.6875rem] font-medium text-text-secondary">
                        <DropletIcon size={10} />
                        <span>{pointPrecip}%</span>
                      </span>
                    )}
                  </div>
                );
              })}
            </div>
          </section>
        )}
      </div>
    </Modal>
  );
}
