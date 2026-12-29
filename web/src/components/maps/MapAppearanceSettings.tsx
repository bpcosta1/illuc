import catalog from "../../../../assets/ui/map-appearance.json";
import { useState, type ReactNode } from "react";
import { useTheme } from "../../lib/theme";
import { useAuth } from "../../lib/auth";
import { useMapsConfig } from "../../lib/maps";
import { baseMaps, categories, defaultMap, densities, iconPacks, isDarkMap, type MapAppearance } from "../../lib/mapAppearance";
import { labelColor, poiImage, symbols, type SymbolName } from "../../lib/poiIcons";
import { DEFAULT_BASEMAP_ATTRIBUTION } from "../../lib/mapPoi";
import { mapBackgrounds } from "../../lib/settingsHelpers";
import { CheckIcon, ChevronRightIcon, CompassIcon, MapIcon, MapPinIcon, RefreshIcon, SlidersIcon } from "../Icons";
import { mutedCopyClass } from "../uiClasses";
import { Attribution, MapStyleCredits } from "./Attribution";
import "../../styles/map-appearance.css";
import {
  settingsCardClass,
  settingsCardDescriptionClass,
  settingsSwitchTrackClass,
} from "../settingsClasses";

// Porto snapshot in 960 x 680 coordinates. Keeping the sample local lets users
// compare styles without WebGL or contacting a tile provider from Settings.
type Place = [x: number, y: number, icon: SymbolName, name: string, tier: number, anchor?: "b" | "t" | "l"];
const sample = catalog.sample as Place[];

function MapPreview({ settings }: { settings: MapAppearance }) {
  const [expanded, setExpanded] = useState(false);
  const dark = isDarkMap(settings.base);
  const tier = densities.indexOf(settings.density);
  return (
    <div className="appearance-preview" data-expanded={expanded}>
      <div className="appearance-preview-pan" role="region" aria-label="Map preview of Porto">
        <svg viewBox={expanded ? "0 0 960 680" : "0 272 960 218"} role="img"
          preserveAspectRatio="xMidYMid slice"
          aria-label={`${settings.base} with ${settings.icons} icons, ${settings.density} density`}>
          <image href={mapBackgrounds[settings.base]} width="960" height="680" />
          {sample.map(([x, y, icon, name, level, anchor]) => {
            const category = symbols[icon].category;
            if ((!expanded && y < 270) || level > tier || !settings.categories.includes(category)) return null;
            const size = level === 0 ? 36 : level === 1 ? 32 : 26;
            const lines = name.split("|");
            const tx = anchor === "l" ? -22 : anchor ? 0 : 22;
            const ty = anchor === "b" ? 32 : anchor === "t" ? -31 : -(lines.length - 1) * 8;
            return (
              <g key={name} transform={`translate(${x} ${y})`}>
                <image href={poiImage(icon, settings.icons, dark)} width={size} height={size} x={-size / 2} y={-size / 2} />
                {settings.labels && level < 2 && lines.map((line, i) => (
                  <text key={line} x={tx} y={ty + i * 17} textAnchor={tx > 0 ? "start" : tx < 0 ? "end" : "middle"}
                    dominantBaseline="central" fill={labelColor(category, settings)} stroke={dark ? "#171c24" : "#ffffff"}
                    strokeWidth="4.5" strokeLinejoin="round" paintOrder="stroke" fontWeight="650" fontSize={level ? 15 : 16}>
                    {line}
                  </text>
                ))}
              </g>
            );
          })}
        </svg>
      </div>
      <button type="button" className="preview-expand" aria-expanded={expanded}
        aria-label={expanded ? "Collapse map preview" : "Expand map preview"} onClick={() => setExpanded(!expanded)}>
        <svg width="18" height="18" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2" aria-hidden="true">
          <path d={expanded ? "M4 9h5V4m6 0v5h5M4 15h5v5m6 0v-5h5" : "M9 4H4v5m11-5h5v5M4 15v5h5m6 0h5v-5"} />
        </svg>
      </button>
      <div className="preview-credit"><Attribution labels={DEFAULT_BASEMAP_ATTRIBUTION} /></div>
    </div>
  );
}

function MapOptionRow({ icon, label, value, children }: {
  icon: ReactNode;
  label: string;
  value: string;
  children: ReactNode;
}) {
  const [expanded, setExpanded] = useState(false);
  return (
    <div className="map-option-row">
      <h4>
        <button type="button" aria-expanded={expanded} onClick={() => setExpanded(!expanded)}>
          {icon}
          {label}
          <span>{value}</span>
          <ChevronRightIcon size={16} />
        </button>
      </h4>
      {expanded && children}
    </div>
  );
}

export function MapAppearanceSettings() {
  const { mapAppearance: settings, setMapAppearance } = useTheme();
  const { api } = useAuth();
  const { config } = useMapsConfig(api);
  function update(patch: Partial<MapAppearance>) {
    setMapAppearance({ ...settings, ...patch });
  }

  return (
    <section className={`${settingsCardClass} map-appearance`} aria-label="Map appearance">
      <div className="appearance-row map-appearance-head">
        <div>
          <h3>Map appearance</h3>
          <p className={settingsCardDescriptionClass}>Saved on this browser, independent of the app theme.</p>
        </div>
        <button type="button" className="map-appearance-reset" onClick={() => setMapAppearance(defaultMap)}>
          <RefreshIcon size={15} />
          <span>Reset map</span>
        </button>
      </div>
      {config && config.style.mode !== "openfreemap" && <p className={`${mutedCopyClass} map-appearance-notice`}>
        {config.style.mode === "custom" ? "This server uses a custom map." : "Maps are disabled on this server."} These preferences apply to built-in OpenFreeMap maps.
      </p>}
      <MapPreview settings={settings} />
      <MapOptionRow icon={<MapIcon size={18} />} label="Base map" value={settings.base}>
        <div className="map-options" role="group" aria-label="Base map">
          {baseMaps.map(base => (
            <button key={base} type="button" aria-pressed={settings.base === base} onClick={() => update({ base })}>
              <img src={mapBackgrounds[base]} alt="" />
              <span>{base}<CheckIcon size={16}/></span>
            </button>
          ))}
        </div>
      </MapOptionRow>
      <MapOptionRow icon={<CompassIcon size={18} />} label="Place icons" value={settings.icons}>
        <div className="map-options map-icons" role="group" aria-label="Point of interest icons">
          {iconPacks.map(icons => (
            <button key={icons} type="button" aria-pressed={settings.icons === icons} onClick={() => update({ icons })}>
              <span className="icon-samples">{(["museum", "coffee", "tree"] as const).map(icon =>
                <img key={icon} width="27" height="27" src={poiImage(icon, icons, false)} alt="" />)}</span>
              <span>{icons}<CheckIcon size={16}/></span>
            </button>
          ))}
        </div>
      </MapOptionRow>
      <MapOptionRow icon={<SlidersIcon size={18} />} label="Label density" value={settings.density}>
        <div className="map-density" role="group" aria-label="Place density">
          {densities.map(density => (
            <button key={density} type="button" aria-pressed={settings.density === density} onClick={() => update({ density })}>{density}</button>
          ))}
        </div>
      </MapOptionRow>
      <MapOptionRow icon={<MapPinIcon size={18} />} label="Place names &amp; categories" value={settings.labels ? "Names on" : "Names off"}>
        <button type="button" role="switch" className="group/settings-switch" aria-checked={settings.labels} onClick={() => update({ labels: !settings.labels })}>
          Show place names <span className={settingsSwitchTrackClass} />
        </button>
        <div className="map-categories" role="group" aria-label="Categories">
          {categories.map(category => {
            const active = settings.categories.includes(category);
            return (
              <button key={category} type="button" aria-pressed={active} onClick={() => update({
                categories: active ? settings.categories.filter(c => c !== category) : [...settings.categories, category],
              })}>
                <CheckIcon size={15}/>{category}
              </button>
            );
          })}
        </div>
      </MapOptionRow>
      <MapStyleCredits dark />
    </section>
  );
}
