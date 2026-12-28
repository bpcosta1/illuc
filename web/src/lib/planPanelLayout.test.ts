import { describe, expect, it } from "vitest";
import {
  PANEL_WIDTH_STORAGE_KEY,
  getPanelBounds,
  getPanelDetents,
  readStoredPanelWidth,
  resolvePanelDetent,
  resolvePanelDrag,
  writeStoredPanelWidth,
} from "./planPanelLayout";

describe("planPanelLayout", () => {
  it("offers two open widths on a wide stage", () => {
    expect(getPanelDetents(1280)).toEqual([
      { id: "default", label: "Default", width: 524 },
      { id: "split", label: "50 / 50", width: 640 },
    ]);
  });

  it("skips split when it would be too close to default and restores it when space allows", () => {
    expect(getPanelDetents(1106).map((detent) => detent.id)).toEqual(["default"]);
    expect(resolvePanelDetent("split", getPanelDetents(1106)).width).toBe(524);
    expect(resolvePanelDetent("split", getPanelDetents(1281)).width).toBe(641);
    expect(resolvePanelDetent("default", getPanelDetents(860)).width).toBe(480);
    expect(getPanelDetents(740).map((detent) => detent.width)).toEqual([360]);
    expect(getPanelBounds(700).canResize).toBe(false);
  });

  it("pulls toward a preset during the drag and resists small reversals at the midpoint", () => {
    const [defaultDetent, splitDetent] = getPanelDetents(1280);
    const start = { width: defaultDetent.width, detent: defaultDetent, edgeCollapse: null };
    expect(resolvePanelDrag(536, 1280, start).width).toBe(524);
    const belowThreshold = resolvePanelDrag(591, 1280, start);
    expect(belowThreshold).toMatchObject({ detent: defaultDetent, width: 542 });
    const aboveThreshold = resolvePanelDrag(593, 1280, belowThreshold);
    expect(aboveThreshold).toMatchObject({ detent: splitDetent, width: 628 });
    expect(resolvePanelDrag(582, 1280, aboveThreshold).detent.id).toBe("split");
    expect(resolvePanelDrag(571, 1280, aboveThreshold).detent.id).toBe("default");
  });

  it("previews either edge and requires a small reversal to leave it", () => {
    const start = { width: 524, detent: resolvePanelDetent("default", getPanelDetents(1280)), edgeCollapse: null };
    const collapsePanel = resolvePanelDrag(350, 1280, start);
    const collapseMap = resolvePanelDrag(810, 1280, start);
    expect(collapsePanel.edgeCollapse).toBe("panel");
    expect(collapseMap.edgeCollapse).toBe("map");
    expect(resolvePanelDrag(370, 1280, collapsePanel).edgeCollapse).toBe("panel");
    expect(resolvePanelDrag(390, 1280, collapsePanel).edgeCollapse).toBeNull();
    expect(resolvePanelDrag(790, 1280, collapseMap).edgeCollapse).toBe("map");
    expect(resolvePanelDrag(770, 1280, collapseMap).edgeCollapse).toBeNull();
  });

  it("stores preset IDs and falls back to default for removed or invalid stored values", () => {
    localStorage.removeItem(PANEL_WIDTH_STORAGE_KEY);
    expect(readStoredPanelWidth()).toBe("default");
    writeStoredPanelWidth("split");
    expect(localStorage.getItem(PANEL_WIDTH_STORAGE_KEY)).toBe("split");
    expect(readStoredPanelWidth()).toBe("split");
    for (const stored of ["compact", "365", "450", "invalid"]) {
      localStorage.setItem(PANEL_WIDTH_STORAGE_KEY, stored);
      expect(readStoredPanelWidth()).toBe("default");
    }
    localStorage.removeItem(PANEL_WIDTH_STORAGE_KEY);
  });
});
