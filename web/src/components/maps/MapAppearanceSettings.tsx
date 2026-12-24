import { useState } from "react";
import { useTheme } from "../../lib/theme";
import { useAuth } from "../../lib/auth";
import { useMapsConfig } from "../../lib/maps";
import { baseMaps, categories, defaultMap, densities, iconPacks, isDarkMap, type MapAppearance } from "../../lib/mapAppearance";
import { labelColor, poiImage, symbols, type SymbolName } from "../../lib/poiIcons";
import { DEFAULT_BASEMAP_ATTRIBUTION } from "../../lib/mapPoi";
import { mapBackgrounds } from "../../lib/settingsHelpers";
import { CheckIcon, RefreshIcon } from "../Icons";
import { Attribution, MapStyleCredits } from "./Attribution";
import "../../styles/map-appearance.css";

// Porto snapshot in 960 x 680 coordinates. Keeping the sample local lets users
// compare styles without WebGL or contacting a tile provider from Settings.
type Place = [x: number, y: number, icon: SymbolName, name: string, tier: number, anchor?: "b" | "t" | "l"];
const sample: Place[] = [
  [348, 64, "books", "Livraria Lello", 0],
  [360, 147, "tower", "Torre dos Clérigos", 0, "b"],
  [576, 159, "rail", "São Bento", 0],
  [540, 347, "church", "Sé do Porto", 0, "b"],
  [287, 451, "museum", "Palácio da Bolsa", 0, "l"],
  [122, 179, "tree", "Parque das|Virtudes", 0, "b"],
  [781, 41, "coffee", "Café Majestic", 0],
  [639, 568, "camera", "Ponte Luís I", 0],
  [495, 511, "shop", "Mercado da Ribeira", 0, "b"],
  [300, 324, "camera", "Miradouro|da Vitória", 1, "b"],
  [50, 71, "coffee", "Viriato", 1],
  [785, 108, "church", "Santo Ildefonso", 1],
  [724, 303, "food", "Shiko", 1],
  [734, 224, "museum", "Teatro São João", 1],
  [461, 238, "coffee", "Mercador Café", 1, "l"],
  [678, 369, "tree", "Jardim Arnaldo Gama", 1],
  [94, 281, "bed", "Hotel das Virtudes", 1],
  [448, 448, "food", "Taberna dos|Mercadores", 1],
  [97, 339, "museum", "Museu de|Arte Sacra", 1, "b"],
  [589, 46, "food", "Costume Bistrô", 1, "b"],
  [727, 649, "church", "Serra do Pilar", 1, "t"],
  [188, 108, "coffee", "Jardim 31", 2],
  [272, 75, "rail", "Carmo", 2, "l"],
  [657, 250, "bed", "Cats Hostel Porto", 2],
  [416, 277, "tower", "Palácio Corrêa de Mello", 2, "b"],
  [195, 366, "tower", "São João Novo", 2, "b"],
  [768, 161, "books", "Biblioteca Batalha", 2],
  [551, 245, "tree", "Vandoma", 2],
  [873, 300, "bed", "Porto Jardim", 2, "b"],
  [673, 430, "food", "A Tasquinha dos Guindais", 2],
  [345, 407, "shop", "Urban Market", 2],
  [419, 110, "food", "Encaixados", 2, "t"],
  [256, 243, "food", "The Door", 2],
  [301, 526, "tower", "Torre da Reboleira", 2, "b"],
  [274, 505, "rail", "Infante", 1],
];

function MapPreview({ settings }: { settings: MapAppearance }) {
  const [expanded, setExpanded] = useState(false);
  const dark = isDarkMap(settings.base);
  const tier = densities.indexOf(settings.density);
  return (
    <div className="appearance-preview" data-expanded={expanded}>
      <div className="appearance-preview-pan" role="region" aria-label="Map preview of Porto">
        <svg viewBox={expanded ? "0 0 960 680" : "0 252 960 352"} role="img"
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

export function MapAppearanceSettings() {
  const { mapAppearance: settings, setMapAppearance } = useTheme();
  const { api } = useAuth();
  const { config } = useMapsConfig(api);
  function update(patch: Partial<MapAppearance>) {
    setMapAppearance({ ...settings, ...patch });
  }
  const summaryParts = [
    settings.base,
    `${settings.icons} icons`,
    `${settings.density} density`,
    ...(settings.labels ? [] : ["Labels hidden"]),
  ];

  return (
    <section className="settings-card map-appearance" aria-label="Map appearance">
      <div className="appearance-row map-appearance-head">
        <div>
          <h3>Map</h3>
          <p className="settings-card-subcopy">{summaryParts.join(" · ")}</p>
        </div>
        <button type="button" className="map-appearance-reset" onClick={() => setMapAppearance(defaultMap)}>
          <RefreshIcon size={15} />
          <span>Reset map</span>
        </button>
      </div>
      {config && config.style.mode !== "openfreemap" && <p className="muted-copy map-appearance-notice">
        {config.style.mode === "custom" ? "This server uses a custom map." : "Maps are disabled on this server."} These preferences apply to built-in OpenFreeMap maps.
      </p>}
      <MapPreview settings={settings} />
      <h4>Base map</h4>
      <div className="map-options" role="group" aria-label="Base map">
        {baseMaps.map(base => (
          <button key={base} type="button" aria-pressed={settings.base === base} onClick={() => update({ base })}>
            <img src={mapBackgrounds[base]} alt="" />
            <span>{base}<CheckIcon size={16}/></span>
          </button>
        ))}
      </div>
      <h4>Point of interest icons</h4>
      <div className="map-options map-icons" role="group" aria-label="Point of interest icons">
        {iconPacks.map(icons => (
          <button key={icons} type="button" aria-pressed={settings.icons === icons} onClick={() => update({ icons })}>
            <span className="icon-samples">{(["museum", "coffee", "tree"] as const).map(icon =>
              <img key={icon} width="27" height="27" src={poiImage(icon, icons, false)} alt="" />)}</span>
            <span>{icons}<CheckIcon size={16}/></span>
          </button>
        ))}
      </div>
      <div className="appearance-row map-details">
        <div className="appearance-row">
          <h4>Place density</h4>
          <div className="map-density" role="group" aria-label="Place density">
            {densities.map(density => (
              <button key={density} type="button" aria-pressed={settings.density === density} onClick={() => update({ density })}>{density}</button>
            ))}
          </div>
        </div>
        <button type="button" role="switch" aria-checked={settings.labels} onClick={() => update({ labels: !settings.labels })}>
          Show place names <span />
        </button>
      </div>
      <div className="appearance-row map-details">
        <h4>Categories</h4>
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
      </div>
      <MapStyleCredits dark />
    </section>
  );
}
