export const PANEL_WIDTH_STORAGE_KEY = "illuc.plan.panelWidth";

export const DEFAULT_PLAN_PANEL_WIDTH = 524;
const MIN_PANEL_WIDTH = 316;
const MIN_MAP_WIDTH = 380;
const MIN_RESIZABLE_STAGE_WIDTH = 740;
const MIN_PRESET_SPACING = 36;
const COLLAPSE_EDGE_THRESHOLD = 210;
const EDGE_COLLAPSE_DRAG_DISTANCE = 160;
const SNAP_HYSTERESIS = 10;
const EDGE_HYSTERESIS = 16;
const MAGNET_RADIUS = 12;
const MAX_DRAG_STRETCH = 22;

export type PanelDetentId = "default" | "split";

interface PanelDetent {
  id: PanelDetentId;
  label: string;
  width: number;
}

export interface PanelDragResult {
  width: number;
  detent: PanelDetent;
  edgeCollapse: "panel" | "map" | null;
}

export function getPanelBounds(stageWidth: number) {
  const maxWidth = stageWidth > 0
    ? Math.max(MIN_PANEL_WIDTH, Math.round(stageWidth - MIN_MAP_WIDTH))
    : 720;
  return {
    minWidth: MIN_PANEL_WIDTH,
    maxWidth,
    canResize: stageWidth === 0 || stageWidth >= MIN_RESIZABLE_STAGE_WIDTH,
  };
}

export function getPanelDetents(stageWidth: number): [PanelDetent, ...PanelDetent[]] {
  const { maxWidth } = getPanelBounds(stageWidth);
  const defaultWidth = Math.min(DEFAULT_PLAN_PANEL_WIDTH, maxWidth);
  const splitWidth = stageWidth > 0 ? Math.round(stageWidth / 2) : 560;
  const detents: [PanelDetent, ...PanelDetent[]] = [
    { id: "default", label: "Default", width: defaultWidth },
  ];
  if (splitWidth <= maxWidth && splitWidth - defaultWidth >= MIN_PRESET_SPACING) {
    detents.push({ id: "split", label: "50 / 50", width: splitWidth });
  }
  return detents;
}

export function resolvePanelDetent(preference: PanelDetentId, detents: readonly [PanelDetent, ...PanelDetent[]]): PanelDetent {
  return detents.find((item) => item.id === preference) ?? detents.at(-1)!;
}

export function resolvePanelDrag(
  rawWidth: number,
  stageWidth: number,
  previous: PanelDragResult,
): PanelDragResult {
  const detents = getPanelDetents(stageWidth);
  const current = resolvePanelDetent(previous.detent.id, detents);
  const distance = (item: PanelDetent) => Math.abs(rawWidth - item.width);
  const nearest = detents.reduce((best, item) => distance(item) < distance(best) ? item : best);
  // A small reversal at the midpoint should keep the current preset.
  const detent = distance(current) - distance(nearest) > SNAP_HYSTERESIS * 2 ? nearest : current;
  const delta = rawWidth - detent.width;
  const stretch = Math.sign(delta) * Math.min(MAX_DRAG_STRETCH, Math.max(0, Math.abs(delta) - MAGNET_RADIUS) / 3);
  const { minWidth, maxWidth } = getPanelBounds(stageWidth);
  const width = Math.round(Math.min(maxWidth, Math.max(minWidth, detent.width + stretch)));
  const collapseThreshold = Math.max(COLLAPSE_EDGE_THRESHOLD, detents[0].width - EDGE_COLLAPSE_DRAG_DISTANCE)
    + (previous.edgeCollapse === "panel" ? EDGE_HYSTERESIS : 0);
  const fullThreshold = Math.min(stageWidth - COLLAPSE_EDGE_THRESHOLD, detents.at(-1)!.width + EDGE_COLLAPSE_DRAG_DISTANCE)
    - (previous.edgeCollapse === "map" ? EDGE_HYSTERESIS : 0);

  let edgeCollapse: PanelDragResult["edgeCollapse"] = null;
  if (rawWidth < collapseThreshold) edgeCollapse = "panel";
  else if (stageWidth > 0 && rawWidth > fullThreshold) edgeCollapse = "map";
  return { width, detent, edgeCollapse };
}

export function readStoredPanelWidth(): PanelDetentId {
  try {
    const raw = localStorage.getItem(PANEL_WIDTH_STORAGE_KEY);
    if (raw === "default" || raw === "split") return raw;
  } catch {
    // Storage may be unavailable.
  }
  return "default";
}

export function writeStoredPanelWidth(detent: PanelDetentId): void {
  try {
    localStorage.setItem(PANEL_WIDTH_STORAGE_KEY, detent);
  } catch {
    // Storage may be unavailable.
  }
}
