import catalog from "../../../assets/ui/map-appearance.json";
import { isDarkMap, type Category, type IconPack, type MapAppearance } from "./mapAppearance";

// Each tuple contains the fill, light label, dark label, and stamp ink.
const colors = catalog.colors as Record<Category, [string, string, string, string]>;

export const symbols = catalog.symbols as Record<keyof typeof catalog.symbols, { category: Category; path: string }>;

export type SymbolName = keyof typeof symbols;

export function labelColor(category: Category, { base, icons }: MapAppearance) {
  const [, label, bright, stamp] = colors[category];
  const dark = isDarkMap(base);
  if (icons === "Ink") return dark ? "#ffffff" : "#1f2528";
  return dark ? bright : icons === "Stamps" ? stamp : label;
}

// The chooser, Porto sample and MapLibre sprite resolver use the same local artwork.
export function poiImage(name: SymbolName, pack: IconPack, night: boolean) {
  const { category, path } = symbols[name];
  const [fill, , neon, stamp] = colors[category];
  const ink = night ? "#fff" : "#1f2528";
  const paper = night ? "#172130" : "white";
  const circle = (color: string, border: string, radius: number) =>
    `<circle r="${radius}" fill="${color}" stroke="${border}" stroke-width="2"/>`;
  const [shape, line, scale] = {
    Ink: [circle(paper, ink, 14), ink, .82],
    Pop: [circle(fill, "white", 16), "white", .86],
    Stamps: [`<rect x="-15" y="-15" width="30" height="30" rx="6" fill="#fff6e2" stroke="${stamp}" stroke-width="2"/>
      <rect x="-12" y="-12" width="24" height="24" rx="3" fill="none" stroke="${stamp}" stroke-opacity=".5"/>`, stamp, .78],
    Outline: ["", night ? neon : fill, 1.08],
    Glow: [circle("#172135", neon, 15), neon, .87],
  }[pack];
  const svg = `<svg xmlns="http://www.w3.org/2000/svg" width="72" height="72" viewBox="-18 -18 36 36">
    ${shape}<g transform="scale(${scale}) translate(-12 -12)" fill="none" stroke-linejoin="round" stroke-linecap="round">
    ${pack === "Outline" ? `<path d="${path}" stroke="${paper}" stroke-width="6"/>` : ""}
    <path d="${path}" stroke="${line}" stroke-width="${pack === "Outline" ? 2.7 : 2.1}"/></g></svg>`;
  return "data:image/svg+xml," + encodeURIComponent(svg);
}
