import { useState } from "react";
import type { DayWeather } from "../../../api/types";
import type { TripDaySlot } from "../../../lib/dates";
import { getStopWeatherCue } from "../../../lib/weather";
import { AlertIcon, ArrowRightIcon, CloseIcon, CloudRainIcon } from "../../Icons";
import { btnClass, btnLinkClass } from "../../uiClasses";
import { gapIconButton, gapTint } from "../gap/gapPresentation";
import { rainyHours } from "./usePlanner";

export function PlannerSuggestion({ day, weather, conflict, open, indoor }: {
  day: TripDaySlot;
  weather?: DayWeather;
  conflict: boolean;
  open: () => void;
  indoor?: (stopId: string) => void;
}) {
  const [dismissed, setDismissed] = useState("");
  const rainy = rainyHours(weather);
  const wet = rainy.length > 0 && day.stops.find((stop) =>
    (!stop.progress || stop.progress === "planned") && getStopWeatherCue(stop, weather));
  const key = JSON.stringify([day.date, conflict, wet && wet.id, rainy]);
  if ((!wet && !conflict) || key === dismissed) return null;
  return (
    <aside className={`relative rounded-[20px] p-4 ${gapTint}`} aria-label="Day suggestion">
      <button type="button" aria-label="Dismiss day suggestion" className={`${gapIconButton} absolute right-1 top-1`} onClick={() => setDismissed(key)}>
        <CloseIcon size={17} />
      </button>
      <h3 className="m-0 flex items-center gap-2 pr-7 text-base font-bold tracking-tight">
        {conflict ? <><AlertIcon size={19} />Resolve a timing conflict</> : <><CloudRainIcon size={19} />Plan around the rain</>}
      </h3>
      <p className="mb-3 mt-1.5 wrap-anywhere text-sm leading-normal">
        {conflict ? "Check which visits can move while keeping your bookings in place."
          : wet && `Rain is possible during ${wet.title}. Check for a better time or find an indoor alternative.`}
      </p>
      <div className="flex flex-wrap gap-2">
        <button type="button" className={btnClass("primary", { compact: true, minHeight: "min-h-10" })} onClick={open}>
          {conflict ? "Review fixes" : "Check other times"} <ArrowRightIcon size={16} />
        </button>
        {wet && indoor && <button type="button" className={btnLinkClass()} onClick={() => indoor(wet.id)}>Explore indoors</button>}
      </div>
    </aside>
  );
}
