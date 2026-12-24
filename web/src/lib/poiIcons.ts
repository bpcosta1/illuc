import { isDarkMap, type Category, type IconPack, type MapAppearance } from "./mapAppearance";

// Each tuple contains the fill, light label, dark label, and stamp ink.
const colors: Record<Category, [string, string, string, string]> = {
  Sights: ["#8755c7", "#623995", "#cda5ff", "#76444e"],
  Food: ["#db591e", "#993708", "#ffb17a", "#a33f1c"],
  Nature: ["#168566", "#116248", "#66e4b2", "#3e6844"],
  Transit: ["#256ad7", "#154fa5", "#77caff", "#305c78"],
  Shops: ["#c13978", "#982257", "#ff93c2", "#873d66"],
  Hotels: ["#4765a0", "#344f82", "#a5baff", "#574f75"],
};

export const symbols = {
  museum: { category: "Sights", path: "M2 9 12 3 22 9Z M5 12v6m4.7-6v6m4.6-6v6m4.7-6v6M2 21h20" },
  tower: { category: "Sights", path: "M6 3v4h4V3h4v4h4V3h2v7l-3 2 1 9H6l1-9-3-2V3Z M12 21v-4" },
  church: { category: "Sights", path: "M12 2v6m-2.5-4h5M7 21V12l5-4 5 4v9M7 14l-4 2v5h18v-5l-4-2M12 21v-4" },
  camera: { category: "Sights", path: "M3 7h4l2-3h6l2 3h4q1 0 1 2v9q0 2-2 2H4q-2 0-2-2V9q0-2 1-2Z M16 13a4 4 0 1 1-8 0 4 4 0 1 1 8 0" },
  coffee: { category: "Food", path: "M3 8h14v5a7 7 0 0 1-14 0Z M17 9h2a3 3 0 0 1 0 6h-2M6 3v1m4-1v1m4-1v1M3 21h15" },
  food: { category: "Food", path: "M4 3v6a4 4 0 0 0 8 0V3M8 3v18M20 21V3q-5 3-4 11h4" },
  tree: { category: "Nature", path: "M12 2 5 11h3l-5 6h18l-5-6h3Z M12 17v5" },
  bus: { category: "Transit", path: "M5 18V6q0-3 3-3h8q3 0 3 3v12H5Zm0-6h14M5 7h14M8 15h.2m7.6 0h.2M7 18v3m10-3v3M2 8v3m20-3v3" },
  rail: { category: "Transit", path: "M8 3h8q4 0 4 4v8q0 3-3 3H7q-3 0-3-3V7q0-4 4-4Z M4 11h16M8 14.5h.2m7.6 0h.2M8 18l-3 4m11-4 3 4" },
  books: { category: "Shops", path: "M12 6Q8 3 2 4v15q6-1 10 2 4-3 10-2V4q-6-1-10 2v15" },
  shop: { category: "Shops", path: "M5 8h14l2 13H3Z M9 10V6a3 3 0 0 1 6 0v4" },
  bed: { category: "Hotels", path: "M2 5v15m20 0v-7q0-4-4-4h-6v6M2 15h20M9 10a2 2 0 1 1-4 0 2 2 0 1 1 4 0" },
  plane: { category: "Transit", path: "M10 9V4a2 2 0 0 1 4 0v5l8 5v2l-8-2v4l2 2v1l-4-1-4 1v-1l2-2v-4l-8 2v-2Z" },
} as const;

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
