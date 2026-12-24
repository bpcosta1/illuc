import { describe, expect, it } from "vitest";
import {
  BALANCED_PANEL_WIDTH,
  COMPACT_PANEL_WIDTH,
  PANEL_WIDTH_STORAGE_KEY,
  clampPanelWidth,
  getPanelBounds,
  getPanelDetents,
  readStoredPanelWidth,
  resolvePanelDrag,
  resolvePanelWidth,
  stepPanelDetent,
  writeStoredPanelWidth,
} from "./planPanelLayout";

describe("planPanelLayout", () => {
  it("computes Compact, Balanced, and 50/50 detents on wide workspaces", () => {
    const detents = getPanelDetents(1106);
    expect(detents).toEqual([
      { id: "compact", label: "Compact", width: COMPACT_PANEL_WIDTH },
      { id: "balanced", label: "Balanced", width: BALANCED_PANEL_WIDTH },
      { id: "split", label: "50 / 50", width: 553 },
    ]);
  });

  it("omits 50/50 detent when the workspace is too narrow to separate it from Balanced", () => {
    const detents = getPanelDetents(860);
    expect(detents.map((d) => d.id)).toEqual(["compact", "balanced"]);
  });

  it("magnetically snaps within 11px of a detent and stays freeform outside the pull zone", () => {
    const snapped = resolvePanelDrag(461, 1106);
    expect(snapped.width).toBe(BALANCED_PANEL_WIDTH);
    expect(snapped.snappedDetent?.id).toBe("balanced");
    expect(snapped.edgeCollapse).toBeNull();

    const freeform = resolvePanelDrag(495, 1106);
    expect(freeform.width).toBe(495);
    expect(freeform.snappedDetent).toBeNull();
    expect(freeform.edgeCollapse).toBeNull();
  });

  it("guides toward only the nearest preset and retains a snap through 20px", () => {
    expect(resolvePanelDrag(410, 1106).guideWidth).toBe(450);
    expect(resolvePanelDrag(409, 1106).guideWidth).toBeNull();
    expect(resolvePanelDrag(462, 1106)).toMatchObject({ width: 462, guideWidth: 450 });
    expect(resolvePanelDrag(470, 1106, "balanced")).toMatchObject({ width: 450, guideWidth: null });
    expect(resolvePanelDrag(471, 1106, "balanced").width).toBe(471);
    expect(resolvePanelDrag(469, 972, "balanced").width).toBe(450);
    expect(resolvePanelDrag(469, 972).guideWidth).toBe(486);
  });

  it("bypasses magnets and guides without disabling bounds or collapse", () => {
    expect(resolvePanelDrag(456, 1106, "balanced", true)).toEqual({
      width: 456, guideWidth: null, snappedDetent: null, edgeCollapse: null,
    });
    expect(resolvePanelDrag(240, 1106, null, true).width).toBe(316);
    expect(resolvePanelDrag(100, 1106, null, true).edgeCollapse).toBe("panel");
  });

  it("preserves an equal split across sizes and respects the map minimum", () => {
    writeStoredPanelWidth("split");
    expect(resolvePanelWidth(readStoredPanelWidth(), 1106)).toBe(553);
    expect(resolvePanelWidth(readStoredPanelWidth(), 1281)).toBe(641);
    expect(resolvePanelWidth(readStoredPanelWidth(), 740)).toBe(360);
    expect(resolvePanelWidth(553, 1281)).toBe(553);
  });

  it("signals edge collapse when dragged past left or right thresholds", () => {
    const collapsePanel = resolvePanelDrag(180, 1106);
    expect(collapsePanel.edgeCollapse).toBe("panel");

    const collapseMap = resolvePanelDrag(920, 1106);
    expect(collapseMap.edgeCollapse).toBe("map");
  });

  it("clamps widths to preserve minimum panel and map space", () => {
    const bounds = getPanelBounds(900);
    expect(bounds.canResize).toBe(true);
    expect(clampPanelWidth(200, 900)).toBe(bounds.minWidth);
    expect(clampPanelWidth(850, 900)).toBe(bounds.maxWidth);
  });

  it("steps cleanly between detents in either direction", () => {
    expect(stepPanelDetent(COMPACT_PANEL_WIDTH, 1106, 1)).toBe(BALANCED_PANEL_WIDTH);
    expect(stepPanelDetent(BALANCED_PANEL_WIDTH, 1106, 1)).toBe(553);
    expect(stepPanelDetent(553, 1106, -1)).toBe(BALANCED_PANEL_WIDTH);
    expect(stepPanelDetent(BALANCED_PANEL_WIDTH, 1106, -1)).toBe(COMPACT_PANEL_WIDTH);
  });

  it("persists and validates stored panel width", () => {
    expect(readStoredPanelWidth()).toBe(BALANCED_PANEL_WIDTH);
    writeStoredPanelWidth(520);
    expect(localStorage.getItem(PANEL_WIDTH_STORAGE_KEY)).toBe("520");
    expect(readStoredPanelWidth()).toBe(520);
    localStorage.setItem(PANEL_WIDTH_STORAGE_KEY, "invalid");
    expect(readStoredPanelWidth()).toBe(BALANCED_PANEL_WIDTH);
  });
});
