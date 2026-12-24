export const PANEL_WIDTH_STORAGE_KEY = "illuc.plan.panelWidth";

export const COMPACT_PANEL_WIDTH = 340;
export const BALANCED_PANEL_WIDTH = 450;
export const MIN_PANEL_WIDTH = 316;
export const MIN_MAP_WIDTH = 380;
const MAGNETIC_SNAP_PX = 11;
const MAGNETIC_RELEASE_PX = 20;
const GUIDE_DISTANCE_PX = 40;
export const COLLAPSE_LEFT_THRESHOLD = 210;
export const COLLAPSE_MAP_THRESHOLD = 210;
export const MIN_RESIZABLE_STAGE_WIDTH = 740;

export type PanelWidth = number | "split";
export type PanelDetentId = "compact" | "balanced" | "split";

export interface PanelDetent {
  id: PanelDetentId;
  label: string;
  width: number;
}

export interface PanelBounds {
  minWidth: number;
  maxWidth: number;
  canResize: boolean;
}

export interface PanelDragResult {
  width: number;
  snappedDetent: PanelDetent | null;
  guideWidth: number | null;
  edgeCollapse: "panel" | "map" | null;
}

export function getPanelBounds(stageWidth: number): PanelBounds {
  if (!Number.isFinite(stageWidth) || stageWidth <= 0) {
    return {
      minWidth: MIN_PANEL_WIDTH,
      maxWidth: 720,
      canResize: true,
    };
  }
  const maxWidth = Math.max(MIN_PANEL_WIDTH, Math.round(stageWidth - MIN_MAP_WIDTH));
  const canResize = stageWidth >= MIN_RESIZABLE_STAGE_WIDTH && maxWidth > MIN_PANEL_WIDTH + 40;
  return {
    minWidth: MIN_PANEL_WIDTH,
    maxWidth,
    canResize,
  };
}

export function getPanelDetents(stageWidth: number): PanelDetent[] {
  const { minWidth, maxWidth } = getPanelBounds(stageWidth);
  const candidates: PanelDetent[] = [
    { id: "compact", label: "Compact", width: COMPACT_PANEL_WIDTH },
    { id: "balanced", label: "Balanced", width: BALANCED_PANEL_WIDTH },
  ];

  if (Number.isFinite(stageWidth) && stageWidth > 0) {
    const splitWidth = Math.min(maxWidth, Math.round(stageWidth * 0.5));
    if (splitWidth >= BALANCED_PANEL_WIDTH + 36) {
      candidates.push({ id: "split", label: "50 / 50", width: splitWidth });
    }
  } else {
    candidates.push({ id: "split", label: "50 / 50", width: 560 });
  }

  const filtered: PanelDetent[] = [];
  for (const detent of candidates) {
    if (detent.width < minWidth || detent.width > maxWidth) continue;
    if (filtered.some((existing) => Math.abs(existing.width - detent.width) < 28)) continue;
    filtered.push(detent);
  }
  return filtered;
}

export function clampPanelWidth(width: number, stageWidth: number): number {
  const safeWidth = Number.isFinite(width) ? width : BALANCED_PANEL_WIDTH;
  const { minWidth, maxWidth } = getPanelBounds(stageWidth);
  return Math.round(Math.min(maxWidth, Math.max(minWidth, safeWidth)));
}

export function resolvePanelWidth(preference: PanelWidth, stageWidth: number): number {
  const half = stageWidth > 0 ? stageWidth / 2 : BALANCED_PANEL_WIDTH;
  return clampPanelWidth(preference === "split" ? half : preference, stageWidth);
}

export function resolvePanelDrag(
  rawWidth: number,
  stageWidth: number,
  previous: PanelDetentId | null = null,
  bypass = false,
): PanelDragResult {
  const width = clampPanelWidth(rawWidth, stageWidth);
  const free = { width, snappedDetent: null, guideWidth: null, edgeCollapse: null };
  if (stageWidth > 0 && rawWidth < COLLAPSE_LEFT_THRESHOLD) {
    return { ...free, edgeCollapse: "panel" };
  }
  if (stageWidth > 0 && stageWidth - rawWidth < COLLAPSE_MAP_THRESHOLD) {
    return { ...free, edgeCollapse: "map" };
  }
  if (bypass) return free;

  let nearest: PanelDetent | null = null;
  let nearestDistance = GUIDE_DISTANCE_PX;
  for (const detent of getPanelDetents(stageWidth)) {
    const distance = Math.abs(rawWidth - detent.width);
    // Keep the current snap through small reversals at the capture boundary.
    const threshold = detent.id === previous ? MAGNETIC_RELEASE_PX : MAGNETIC_SNAP_PX;
    if (distance <= threshold) {
      return { ...free, width: detent.width, snappedDetent: detent };
    }
    if (distance <= nearestDistance) {
      nearest = detent;
      nearestDistance = distance;
    }
  }
  return { ...free, guideWidth: nearest?.width ?? null };
}

export function stepPanelDetent(
  currentWidth: number,
  stageWidth: number,
  direction: -1 | 1,
): number {
  const detents = getPanelDetents(stageWidth);
  if (detents.length === 0) return clampPanelWidth(currentWidth, stageWidth);
  if (direction > 0) {
    const next = detents.find((detent) => detent.width > currentWidth + 6);
    return next ? next.width : detents[detents.length - 1]!.width;
  }
  const previous = [...detents].reverse().find((detent) => detent.width < currentWidth - 6);
  return previous ? previous.width : detents[0]!.width;
}

export function readStoredPanelWidth(): PanelWidth {
  try {
    const raw = localStorage.getItem(PANEL_WIDTH_STORAGE_KEY);
    if (!raw) return BALANCED_PANEL_WIDTH;
    if (raw === "split") return raw;
    const parsed = Number(raw);
    if (!Number.isFinite(parsed) || parsed < MIN_PANEL_WIDTH || parsed > 1200) {
      return BALANCED_PANEL_WIDTH;
    }
    return Math.round(parsed);
  } catch {
    return BALANCED_PANEL_WIDTH;
  }
}

export function writeStoredPanelWidth(width: PanelWidth): void {
  try {
    localStorage.setItem(PANEL_WIDTH_STORAGE_KEY, width === "split" ? width : String(Math.round(width)));
  } catch {
    // Storage may be unavailable.
  }
}
