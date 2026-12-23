import { useMemo } from "react";
import { getAvailableTimeZones } from "../lib/dates";

export const TIMEZONE_DATALIST_ID = "illuc-iana-timezones";

export function TimeZoneDatalist() {
  const zones = useMemo(() => getAvailableTimeZones(), []);
  return (
    <datalist id={TIMEZONE_DATALIST_ID}>
      {zones.map((zone) => (
        <option key={zone} value={zone} />
      ))}
    </datalist>
  );
}
