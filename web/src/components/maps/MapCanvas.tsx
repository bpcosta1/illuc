import { useEffect, useRef, useState, type MutableRefObject } from "react";
import type { FeatureCollection, LineString } from "geojson";
import type { GeoJSONSource, Map as LibreMap, Marker as LibreMarker } from "maplibre-gl";
import "maplibre-gl/dist/maplibre-gl.css";
import workerUrl from "maplibre-gl/dist/maplibre-gl-worker.mjs?worker&url";
import { MapPinIcon } from "../Icons";
import { btnClass } from "../uiClasses";
import { mapGlassOverlayClass } from "./mapUiClasses";
import type { PinnedLocation } from "../../api/types";
import { pinExtent, type Coordinates, type MapBounds } from "../../lib/maps";
import { isDarkMap, type MapAppearance } from "../../lib/mapAppearance";
import {
  computeGlobeMinZoom,
  globeTransitionEndZoom,
  globeTransitionStartZoom,
  isOnVisibleHemisphere,
  landmarkIcon,
  maxPitchForZoom,
  midtownCamera,
  pitchFlattenStartZoom,
  styleMap,
  withAdaptiveGlobe,
} from "../../lib/mapStyle";
import { poiImage, symbols, type SymbolName } from "../../lib/poiIcons";
import { extractMapPoi, extractMapPoiVisual, type PoiVisual } from "../../lib/mapPoi";
import type { MapPin, MapPinOccurrence } from "../../lib/mapPinLayout";

export type { MapPin, MapPinOccurrence };

export interface CameraPadding {
  top: number;
  bottom: number;
  left: number;
  right: number;
}

export interface MapCameraView {
  pitch: number;
  bearing: number;
}

export interface MapCameraSnapshot {
  center: Coordinates;
  zoom: number;
  pitch: number;
  bearing: number;
}

export interface MapViewportSnapshot {
  bounds: MapBounds;
  zoom: number;
}

export interface MapCanvasControls {
  fitPins: () => void;
  fitAllPins: () => void;
  getCenter: () => Coordinates | null;
  getBounds: () => MapBounds | null;
  zoomIn: () => void;
  zoomOut: () => void;
  toggle3D: () => void;
  resetNorth: () => void;
  midtown: (close: boolean) => void;
}

export type MapLines = FeatureCollection<LineString, {
  color: string;
  casing: string;
  offset: number;
  pairKey?: string;
  dashed?: boolean;
}>;

interface MapCanvasProps {
  styleUrl: string;
  appearance?: MapAppearance;
  pins: MapPin[];
  fitPins?: MapPin[];
  lines: MapLines;
  selected?: string;
  focus?: { point: Coordinates };
  fitKey: string;
  fitWithPadding?: boolean;
  initialCenter?: Coordinates | null;
  initialCamera?: MapCameraSnapshot | null;
  cameraPadding?: CameraPadding;
  pinMode: boolean;
  selectPoiInPinMode?: boolean;
  basemapAttribution?: string[];
  hideBuiltInActions?: boolean;
  itineraryLabels?: boolean;
  controlsRef?: MutableRefObject<MapCanvasControls | null>;
  onPhaseChange?: (phase: "loading" | "ready" | "failed") => void;
  onCameraViewChange?: (view: MapCameraView) => void;
  onCameraSnapshotChange?: (snapshot: MapCameraSnapshot) => void;
  onTogglePin?: () => void;
  onPin: (point: Coordinates) => void;
  onSelect: (id: string) => void;
  onSelectMapPoi?: (location: PinnedLocation, visual?: PoiVisual) => void;
  onVisibleLandmarksChange?: (landmarks: PinnedLocation[]) => void;
  onViewportChange?: (viewport: MapViewportSnapshot) => void;
  onBackgroundClick?: () => void;
  onRetry: () => void;
}

const lineSource = "illuc-itinerary-lines";
const defaultPadding: CameraPadding = { top: 84, bottom: 56, left: 52, right: 52 };
const maxMapPitch = 65;
const default3DPitch = 52;

function prefersReducedMotion() {
  return typeof window !== "undefined" && window.matchMedia?.("(prefers-reduced-motion: reduce)").matches;
}

function fit(map: LibreMap, points: Coordinates[], padding: CameraPadding, allowPinLabels = false) {
  if (!points.length) return;
  const extent = pinExtent(points);
  if (extent[0][0] === extent[1][0] && extent[0][1] === extent[1][1]) {
    map.jumpTo({ center: points[0], zoom: 14, padding });
  } else {
    // setPadding already reserves the panels. fitBounds padding is additive.
    const canvas = map.getCanvas();
    const horizontal = allowPinLabels ? Math.max(0, Math.min(42, (canvas.clientWidth - padding.left - padding.right - 120) / 2)) : 0;
    const vertical = allowPinLabels ? Math.max(0, Math.min(22, (canvas.clientHeight - padding.top - padding.bottom - 100) / 2)) : 0;
    map.fitBounds(extent, {
      maxZoom: 15,
      duration: 0,
      padding: { left: horizontal, right: horizontal, top: vertical, bottom: vertical },
    });
  }
}

function mapExtent({ pins, fitPins, lines }: MapCanvasProps, includeAllPins = false) {
  const sourcePins = pins.filter((pin) => pin.variant !== "landmark");
  const targetPins = includeAllPins ? sourcePins : (fitPins ?? sourcePins);
  const points = targetPins.map((pin) => pin.position);
  // Routes to distant endpoints must not pull the default camera out of the city.
  if (targetPins.length < sourcePins.length) return points;
  for (const feature of lines.features) {
    for (const [longitude, latitude] of feature.geometry.coordinates) {
      if (longitude !== undefined && latitude !== undefined) points.push([longitude, latitude]);
    }
  }
  return points;
}

const LANDMARK_DISCOVERY_LAYERS = [
  "poi-curated-landmarks",
  "poi-landmarks",
  "poi-attractions",
] as const;

const PROMINENT_LANDMARK_CLASSES = new Set([
  "tower",
  "church",
  "cathedral",
  "museum",
  "monument",
  "castle",
  "palace",
  "attraction",
  "landmark",
  "stadium",
  "station",
  "park",
  "garden",
  "gallery",
  "theatre",
  "theater",
  "memorial",
  "zoo",
  "aquarium",
  "bridge",
  "square",
  "plaza",
]);

function queryVisibleLandmarks(
  active: LibreMap,
  padding: CameraPadding,
  basemapAttribution?: string[],
): PinnedLocation[] {
  const zoom = active.getZoom();
  if (zoom < 12.0 || zoom > 17.8) return [];
  const canvas = active.getCanvas();
  const left = Math.max(0, padding.left - 8);
  const top = 48;
  const right = Math.max(left + 1, canvas.clientWidth - 44);
  const bottom = Math.max(top + 1, canvas.clientHeight - 44);
  if (right - left < 160 || bottom - top < 140) return [];

  const layers = LANDMARK_DISCOVERY_LAYERS.filter((layerId) => Boolean(active.getLayer(layerId)));
  if (!layers.length) return [];

  const features = active.queryRenderedFeatures(
    [
      [left, top],
      [right, bottom],
    ],
    { layers },
  );
  if (!features.length) return [];

  interface Candidate {
    location: PinnedLocation;
    priority: number;
    rank: number;
    px: number;
    py: number;
  }

  const candidates: Candidate[] = [];
  const seenNames = new Set<string>();

  for (const feature of features) {
    if (feature.geometry?.type !== "Point") continue;
    const coords = feature.geometry.coordinates as [number, number];
    if (!Number.isFinite(coords[0]) || !Number.isFinite(coords[1])) continue;
    const props = (feature.properties ?? {}) as Record<string, unknown>;
    const layerId = feature.layer?.id ?? "";
    const isCurated = layerId === "poi-curated-landmarks";
    const cls = String(props.subclass ?? props.class ?? "").toLowerCase();
    if (!isCurated && layerId === "poi-attractions" && !PROMINENT_LANDMARK_CLASSES.has(cls)) {
      continue;
    }
    const poi = extractMapPoi([feature], normalizedPoint(coords[0], coords[1]), basemapAttribution);
    if (!poi) continue;
    const normName = poi.name.trim().toLowerCase();
    if (!normName || seenNames.has(normName)) continue;
    seenNames.add(normName);

    const projected = active.project([poi.longitude, poi.latitude]);
    const priority = isCurated ? 0 : layerId === "poi-landmarks" ? 1 : 2;
    const rawRank = Number(props.rank);
    const rank = Number.isFinite(rawRank) ? rawRank : 500;
    candidates.push({
      location: poi,
      priority,
      rank,
      px: projected.x,
      py: projected.y,
    });
  }

  candidates.sort((a, b) => a.priority - b.priority || a.rank - b.rank);

  const selected: Candidate[] = [];
  for (const candidate of candidates) {
    if (selected.length >= 10) break;
    // MapLibre already de-collides curated landmarks; keep tighter spacing so adjacent
    // Midtown icons like Grand Central Terminal and Chrysler Building both load photos.
    const minPx = candidate.priority === 0 ? 30 : 74;
    const tooClose = selected.some(
      (existing) => Math.hypot(existing.px - candidate.px, existing.py - candidate.py) < minPx,
    );
    if (tooClose) continue;
    selected.push(candidate);
  }
  return selected.map((item) => item.location);
}

function normalizedPoint(lng: number, lat: number): Coordinates {
  return [Number(lng.toFixed(7)), Number(lat.toFixed(7))];
}

function buildHeartBadge(secondary = false): HTMLSpanElement {
  const ns = "http://www.w3.org/2000/svg";
  const badge = document.createElement("span");
  badge.className = secondary
    ? "map-marker-heart map-marker-heart--secondary"
    : "map-marker-heart";
  badge.setAttribute("aria-hidden", "true");
  const svg = document.createElementNS(ns, "svg");
  svg.setAttribute("viewBox", "0 0 24 24");
  svg.setAttribute("width", secondary ? "9" : "11");
  svg.setAttribute("height", secondary ? "9" : "11");
  svg.setAttribute("fill", "currentColor");
  const path = document.createElementNS(ns, "path");
  path.setAttribute(
    "d",
    "M12 20.6c-.35 0-.7-.13-.96-.38C6.9 16.4 3.5 13.3 3.5 9.4 3.5 6.3 5.9 4 8.9 4c1.6 0 2.9.78 3.1 1.72C12.2 4.78 13.5 4 15.1 4c3 0 5.4 2.3 5.4 5.4 0 3.9-3.4 7-7.54 10.82-.26.25-.61.38-.96.38Z",
  );
  svg.appendChild(path);
  badge.appendChild(svg);
  return badge;
}

function buildStopBadge(
  label: string,
  overflowCount?: number,
  placement: "top-right" | "bottom-right" = "top-right",
): HTMLSpanElement {
  const wrap = document.createElement("span");
  wrap.className =
    placement === "bottom-right"
      ? "map-marker-badge-group map-marker-badge-group--bottom"
      : "map-marker-badge-group";
  wrap.setAttribute("aria-hidden", "true");

  const primary = document.createElement("span");
  primary.className = "map-marker-badge";
  primary.textContent = label;
  wrap.appendChild(primary);

  if (overflowCount && overflowCount > 0) {
    const extra = document.createElement("span");
    extra.className = "map-marker-badge map-marker-badge--overflow";
    extra.textContent = `+${overflowCount}`;
    wrap.appendChild(extra);
  }
  return wrap;
}

function buildMedallionGlyphSvg(symbol?: SymbolName): SVGSVGElement {
  const ns = "http://www.w3.org/2000/svg";
  const svg = document.createElementNS(ns, "svg");
  svg.setAttribute("viewBox", "0 0 24 24");
  svg.setAttribute("width", "19");
  svg.setAttribute("height", "19");
  svg.setAttribute("aria-hidden", "true");
  svg.classList.add("map-medallion-glyph");
  const path = document.createElementNS(ns, "path");
  if (symbol && symbols[symbol]) {
    path.setAttribute("d", symbols[symbol].path);
  } else {
    path.setAttribute(
      "d",
      "M12 21s-6.5-5.3-6.5-11a6.5 6.5 0 1 1 13 0c0 5.7-6.5 11-6.5 11ZM12 12.2a2.2 2.2 0 1 0 0-4.4 2.2 2.2 0 0 0 0 4.4Z",
    );
  }
  svg.appendChild(path);
  return svg;
}

function buildConicRing(dayColors?: readonly string[]): string {
  if (!dayColors || dayColors.length <= 1) {
    return dayColors?.[0] ?? "#111111";
  }
  const step = 360 / dayColors.length;
  const stops = dayColors.map(
    (color, index) => `${color} ${Math.round(index * step)}deg ${Math.round((index + 1) * step)}deg`,
  );
  return `conic-gradient(from -45deg, ${stops.join(", ")})`;
}

function buildPoiPinSvg(symbol?: SymbolName, saved = false): SVGSVGElement {
  const ns = "http://www.w3.org/2000/svg";
  const svg = document.createElementNS(ns, "svg");
  svg.setAttribute("viewBox", "0 0 40 48");
  svg.setAttribute("width", "38");
  svg.setAttribute("height", "46");
  svg.setAttribute("aria-hidden", "true");
  svg.classList.add("map-poi-pin-svg");

  const shadow = document.createElementNS(ns, "ellipse");
  shadow.setAttribute("cx", "20");
  shadow.setAttribute("cy", "43.5");
  shadow.setAttribute("rx", "6.5");
  shadow.setAttribute("ry", "2.4");
  shadow.classList.add("map-poi-pin-shadow");
  svg.appendChild(shadow);

  const shape = document.createElementNS(ns, "path");
  shape.setAttribute(
    "d",
    "M20 3C11.716 3 5 9.716 5 18c0 9.6 10.6 20.4 13.9 24.1.6.7 1.6.7 2.2 0C24.4 38.4 35 27.6 35 18 35 9.716 28.284 3 20 3Z",
  );
  shape.classList.add("map-poi-pin-body");
  svg.appendChild(shape);

  if (symbol && symbols[symbol]) {
    const g = document.createElementNS(ns, "g");
    g.setAttribute("transform", "translate(20 18) scale(0.7) translate(-12 -12)");
    g.classList.add("map-poi-pin-glyph");
    const glyph = document.createElementNS(ns, "path");
    glyph.setAttribute("d", symbols[symbol].path);
    g.appendChild(glyph);
    svg.appendChild(g);
  } else if (saved) {
    const g = document.createElementNS(ns, "g");
    g.setAttribute("transform", "translate(20 18) scale(0.66) translate(-12 -12)");
    g.classList.add("map-poi-pin-bookmark");
    const bookmark = document.createElementNS(ns, "path");
    bookmark.setAttribute("d", "M6.5 4h11a1.5 1.5 0 0 1 1.5 1.5V20.5l-7-4.3-7 4.3V5.5A1.5 1.5 0 0 1 6.5 4Z");
    g.appendChild(bookmark);
    svg.appendChild(g);
  } else {
    const dot = document.createElementNS(ns, "circle");
    dot.setAttribute("cx", "20");
    dot.setAttribute("cy", "18");
    dot.setAttribute("r", "4.5");
    dot.classList.add("map-poi-pin-dot");
    svg.appendChild(dot);
  }

  return svg;
}

export function MapCanvas(props: MapCanvasProps) {
  const {
    styleUrl, appearance, fitKey, focus, selected, lines, pins, pinMode,
    cameraPadding = defaultPadding, hideBuiltInActions = false, controlsRef, onPhaseChange,
  } = props;
  const containerRef = useRef<HTMLDivElement>(null);
  const stateRef = useRef(props);
  const mapRef = useRef<LibreMap | null>(null);
  const redrawRef = useRef<(() => void) | null>(null);
  const unlockPitchFor3DRef = useRef<(() => void) | null>(null);
  const cameraRef = useRef<MapCameraSnapshot | null>(props.initialCamera ?? null);
  const restoreCameraRef = useRef(Boolean(props.initialCamera));
  const skipNextFitRef = useRef(Boolean(props.initialCamera));
  const [phase, setPhase] = useState<"loading" | "ready" | "failed">("loading");
  const [degraded, setDegraded] = useState(false);
  const [cameraState, setCameraState] = useState<{ center: string; zoom: number; pitch: number; bearing: number }>();

  useEffect(() => { stateRef.current = props; }, [props]);
  useEffect(() => { onPhaseChange?.(phase); }, [phase, onPhaseChange]);

  useEffect(() => {
    let disposed = false;
    let loaded = false;
    let failed = false;
    let map: LibreMap | undefined;
    let resize: ResizeObserver | undefined;
    let landmarkTimer = 0;
    const markers = new Map<string, LibreMarker>();
    const failedPhotoUrls = new Set<string>();

    function clearMap() {
      window.clearTimeout(landmarkTimer);
      resize?.disconnect();
      for (const marker of markers.values()) marker.remove();
      markers.clear();
      if (map) {
        const center = map.getCenter().wrap();
        const snapshot: MapCameraSnapshot = {
          center: [center.lng, center.lat],
          zoom: map.getZoom(),
          pitch: map.getPitch(),
          bearing: map.getBearing(),
        };
        cameraRef.current = snapshot;
        stateRef.current.onCameraSnapshotChange?.(snapshot);
        restoreCameraRef.current = true;
        skipNextFitRef.current = true;
      }
      map?.remove();
      map = undefined;
      mapRef.current = null;
      redrawRef.current = null;
      unlockPitchFor3DRef.current = null;
    }

    function fail() {
      if (disposed || failed) return;
      failed = true;
      window.clearTimeout(deadline);
      clearMap();
      setPhase("failed");
    }

    const deadline = window.setTimeout(fail, 15_000);
    void import("maplibre-gl").then(({ Map, Marker, setWorkerUrl }) => {
      if (disposed || failed || !containerRef.current) return;
      setWorkerUrl(workerUrl);
      setPhase("loading");
      const { pins, fitPins, initialCenter } = stateRef.current;
      const initialPins = fitPins && fitPins.length > 0 ? fitPins : pins;
      const restored = restoreCameraRef.current ? cameraRef.current : null;
      const initialMinZoom = computeGlobeMinZoom(containerRef.current);
      const initialZoom = Math.max(
        initialMinZoom,
        restored?.zoom ?? (initialPins.length ? 13 : initialCenter ? 12 : initialMinZoom),
      );
      const initialMaxPitch = maxPitchForZoom(initialZoom, maxMapPitch);
      const active = new Map({
        container: containerRef.current,
        style: styleUrl,
        transformStyle: (_, style) => (appearance ? styleMap(style, appearance) : withAdaptiveGlobe(style)),
        center: restored?.center ?? initialPins[0]?.position ?? initialCenter ?? [0, 20],
        zoom: initialZoom,
        pitch: Math.min(restored?.pitch ?? 0, initialMaxPitch),
        bearing: restored?.bearing ?? 0,
        maxPitch: initialMaxPitch,
        dragRotate: { around: "center", movement: "linear" },
        pitchWithRotate: true,
        touchPitch: true,
        attributionControl: false,
        scrollZoom: true,
        minZoom: initialMinZoom,
        maxZoom: 19,
      });
      map = active;
      if (appearance) {
        active.setMissingStyleImageResolver(async id => {
          const key = id.slice(4);
          const dark = isDarkMap(appearance.base);
          const source = landmarkIcon(id, dark) ??
            (id.startsWith("poi-") && Object.hasOwn(symbols, key) ? poiImage(key as SymbolName, appearance.icons, dark) : null);
          if (!source) return;
          try {
            const image = new Image();
            image.src = source;
            await image.decode();
            if (!disposed && !failed && !active.hasImage(id)) active.addImage(id, image, { pixelRatio: 2 });
          } catch {
            // Keep loading the map even if one optional icon fails to decode.
          }
        });
      }
      mapRef.current = active;
      active.on("error", (event) => {
        const err = (event as { error?: { name?: string }; tile?: unknown })?.error;
        if (err?.name === "AbortError") return;
        const isTileError = Boolean((event as { tile?: unknown })?.tile);
        if (!loaded) {
          if (isTileError) setDegraded(true);
          else queueMicrotask(fail);
        } else {
          setDegraded(true);
        }
      });
      active.on("webglcontextlost", () => queueMicrotask(fail));
      active.on("click", (event) => {
        if (!loaded) return;
        const { lng, lat } = event.lngLat.wrap();
        const clickPoint = normalizedPoint(lng, lat);
        const {
          pinMode: isPinMode,
          selectPoiInPinMode,
          basemapAttribution,
          onPin,
          onSelectMapPoi,
          onBackgroundClick,
        } = stateRef.current;
        if (isPinMode) {
          if (selectPoiInPinMode && onSelectMapPoi) {
            const features = active.queryRenderedFeatures([
              [event.point.x - 8, event.point.y - 8],
              [event.point.x + 8, event.point.y + 8],
            ]);
            const poi = extractMapPoi(features, clickPoint, basemapAttribution);
            if (poi) {
              onSelectMapPoi(poi, extractMapPoiVisual(features));
              return;
            }
          }
          onPin(clickPoint);
          return;
        }
        const features = active.queryRenderedFeatures([
          [event.point.x - 8, event.point.y - 8],
          [event.point.x + 8, event.point.y + 8],
        ]);
        const poi = extractMapPoi(features, clickPoint, basemapAttribution);
        if (poi) {
          onSelectMapPoi?.(poi, extractMapPoiVisual(features));
        } else {
          onBackgroundClick?.();
        }
      });

      let lastHoverCheck = 0;
      active.on("mousemove", (event) => {
        if (!loaded || stateRef.current.pinMode || active.isMoving()) return;
        const now = performance.now();
        if (now - lastHoverCheck < 40) return;
        lastHoverCheck = now;
        const features = active.queryRenderedFeatures([
          [event.point.x - 4, event.point.y - 4],
          [event.point.x + 4, event.point.y + 4],
        ]);
        const { lng, lat } = event.lngLat.wrap();
        const poi = extractMapPoi(
          features,
          normalizedPoint(lng, lat),
          stateRef.current.basemapAttribution,
        );
        const nextCursor = poi ? "pointer" : "";
        const canvas = active.getCanvas();
        if (canvas.style.cursor !== nextCursor) {
          canvas.style.cursor = nextCursor;
        }
      });

      function redrawPins() {
        const { pins, selected, cameraPadding } = stateRef.current;
        const center = active.getCenter().wrap();
        const zoom = active.getZoom();
        const isGlobeActive = zoom < globeTransitionEndZoom;
        const canvas = active.getCanvas();
        const groups = new globalThis.Map<string, MapPin[]>();
        const occupiedNonLandmarks: Array<{ x: number; y: number }> = [];
        const landmarkCandidates: Array<{ pin: MapPin; x: number; y: number }> = [];

        const padLeft = cameraPadding?.left ?? 0;
        const padRight = cameraPadding?.right ?? 0;
        const padTop = Math.max(56, cameraPadding?.top ?? 56);
        const padBottom = Math.max(36, cameraPadding?.bottom ?? 36);
        const visibleWidth = Math.max(0, canvas.clientWidth - padLeft - padRight);
        const visibleHeight = Math.max(0, canvas.clientHeight - padTop - padBottom);

        for (const pin of pins) {
          const [lng, lat] = pin.position;
          const onFrontHemisphere = !isGlobeActive || isOnVisibleHemisphere([center.lng, center.lat], pin.position);
          const projectedPosition: Coordinates = isGlobeActive
            ? [lng, lat]
            : [lng + Math.round((center.lng - lng) / 360) * 360, lat];
          const pixel = active.project(projectedPosition);
          if (pin.variant === "landmark" && pin.id !== selected) {
            if (!onFrontHemisphere || zoom < 10.2) continue;
            if (
              pixel.x < padLeft + 24 ||
              pixel.x > canvas.clientWidth - padRight - 24 ||
              pixel.y < padTop + 18 ||
              pixel.y > canvas.clientHeight - padBottom - 24
            ) {
              continue;
            }
            landmarkCandidates.push({ pin, x: pixel.x, y: pixel.y });
            continue;
          }
          if (!isGlobeActive && (pixel.x < -72 || pixel.y < -72 || pixel.x > canvas.clientWidth + 72 || pixel.y > canvas.clientHeight + 72)) {
            if (pin.id !== selected) continue;
          }
          occupiedNonLandmarks.push({ x: pixel.x, y: pixel.y });
          const groupId = pin.cluster && onFrontHemisphere && zoom < 16 && pin.id !== selected
            ? `cell-${Math.round(pixel.x / 44)}-${Math.round(pixel.y / 44)}`
            : `pin-${pin.id}`;
          const group = groups.get(groupId);
          if (group) group.push(pin);
          else groups.set(groupId, [pin]);
        }

        // Screen-space de-collision for discovered landmarks in importance order so
        // medallions stay legible without overlapping itinerary stops or each other.
        if (landmarkCandidates.length > 0 && visibleWidth >= 140 && visibleHeight >= 120) {
          const maxVisibleLandmarks = Math.max(
            6,
            Math.min(20, Math.floor((visibleWidth * visibleHeight) / 38_000)),
          );
          const minXGap = zoom >= 14.5 ? 76 : 94;
          const minYGap = zoom >= 14.5 ? 58 : 70;
          const placedLandmarks: Array<{ x: number; y: number }> = [];

          for (const candidate of landmarkCandidates) {
            if (placedLandmarks.length >= maxVisibleLandmarks) break;
            const hitsStop = occupiedNonLandmarks.some(
              (point) => Math.hypot(point.x - candidate.x, point.y - candidate.y) < 62,
            );
            if (hitsStop) continue;
            const hitsLandmark = placedLandmarks.some(
              (point) =>
                Math.abs(point.x - candidate.x) < minXGap &&
                Math.abs(point.y - candidate.y) < minYGap,
            );
            if (hitsLandmark) continue;
            placedLandmarks.push({ x: candidate.x, y: candidate.y });
            groups.set(`pin-${candidate.pin.id}`, [candidate.pin]);
          }
        }

        const desired = new Set<string>();
        const stack = new globalThis.Map<string, number>();
        for (const group of groups.values()) {
          const first = group[0]!;
          const clustered = group.length > 1;
          const isPoi = !clustered && first.variant === "poi";
          const isLandmark = !clustered && first.variant === "landmark";
          const existingCandidateKey = clustered
            ? group.map((pin) => pin.id).join("|")
            : null;
          const isSelected = !clustered && first.id === selected;
          const hasPhoto =
            !clustered && Boolean(first.imageUrl) && !failedPhotoUrls.has(first.imageUrl!);
          const hasMultiDayRing = !clustered && (first.dayColors?.length ?? 0) > 1;
          const useMedallion =
            !clustered &&
            (isLandmark || hasPhoto || (isPoi && Boolean(first.saved)) || (!isPoi && hasMultiDayRing));
          const useTeardropPoi = isPoi && !useMedallion;
          const key = clustered
            ? existingCandidateKey!
            : useTeardropPoi
              ? `poi:${first.id}`
              : useMedallion
                ? `medallion:${first.id}`
                : `pin:${first.id}`;
          const coordinateKey = first.position.join(",");
          const offset = stack.get(coordinateKey) ?? 0;
          stack.set(coordinateKey, offset + 1);
          desired.add(key);
          let marker = markers.get(key);
          if (!marker) {
            const button = document.createElement("button");
            button.type = "button";
            button.addEventListener("click", (event) => {
              event.stopPropagation();
              const currentPins = stateRef.current.pins;
              if (clustered) {
                const current = group.map((pin) => currentPins.find((item) => item.id === pin.id)?.position)
                  .filter((point): point is Coordinates => Boolean(point));
                if (!current[0]) return;
                active.jumpTo({ center: current[0], zoom: Math.min(16, active.getZoom() + 2.5) });
              } else stateRef.current.onSelect(first.id);
            });
            marker = new Marker({
              element: button,
              anchor: useTeardropPoi ? "bottom" : "center",
              opacityWhenCovered: "0",
            })
              .setLngLat(first.position)
              .addTo(active);
            markers.set(key, marker);
          }
          const button = marker.getElement();
          marker.setLngLat(first.position).setOffset([offset * 30, useTeardropPoi ? 13 : 0]);
          const hasSavedHeart = !clustered && Boolean(first.saved);
          const hasScheduledVisits = !clustered && Boolean(first.occurrences?.length);
          const isSubtleSaved = !clustered && Boolean(first.subtleSaved) && !isSelected;

          button.classList.add("map-marker");
          button.classList.toggle("map-marker--cluster", clustered);
          button.classList.toggle("map-marker--poi", isPoi);
          button.classList.toggle("map-marker--landmark", isLandmark);
          button.classList.toggle("map-marker--teardrop", useTeardropPoi);
          button.classList.toggle("map-marker--medallion", useMedallion);
          button.classList.toggle("map-marker--photo", hasPhoto);
          button.classList.toggle("map-marker--saved", hasSavedHeart);
          button.classList.toggle("map-marker--subtle-saved", isSubtleSaved);
          button.classList.toggle("map-marker--multi-day", hasMultiDayRing);
          button.classList.toggle("map-marker--selected", isSelected);
          button.style.setProperty("--pin-color", first.color);
          if (hasMultiDayRing) {
            button.style.setProperty("--pin-ring", buildConicRing(first.dayColors));
          } else {
            button.style.removeProperty("--pin-ring");
          }

          const occurrenceCount = first.occurrences?.length ?? 0;
          button.setAttribute(
            "aria-label",
            clustered ? `Zoom to ${group.length} places` : `Map pin for ${first.title}`,
          );
          if (!clustered) button.setAttribute("aria-pressed", String(isSelected));
          if (isPoi) {
            button.dataset.poiSymbol = first.poiSymbol ?? (first.saved ? "bookmark" : "default");
          } else {
            delete button.dataset.poiSymbol;
          }

          const { cameraPadding, itineraryLabels } = stateRef.current;
          const rightEdge = canvas.clientWidth - (cameraPadding?.right ?? 0);
          const leftEdge = cameraPadding?.left ?? 0;
          const x = active.project(first.position).x;
          const labelWidth = Math.min(142, first.title.length * 7 + 20) + 24;
          const rightSpace = rightEdge - x;
          const leftSpace = x - leftEdge;
          button.classList.toggle("map-marker--label-left", rightSpace < labelWidth && leftSpace > rightSpace);
          const roomForLabels = zoom >= globeTransitionStartZoom && visibleWidth >= 440 && visibleHeight >= 180;
          const roomForLandmarkLabels = zoom >= 10.2 && rightEdge - leftEdge >= 260;
          const nonLandmarkCount = pins.filter((item) => item.variant !== "landmark").length;
          const showItineraryLabel = zoom >= globeTransitionStartZoom && itineraryLabels && nonLandmarkCount <= 7 && x > leftEdge &&
            x < rightEdge && Math.max(leftSpace, rightSpace) >= labelWidth;
          button.dataset.name =
            !clustered &&
            visibleHeight >= 100 &&
            (isSelected ||
              (isLandmark && roomForLandmarkLabels) ||
              (!isPoi && !isLandmark && (itineraryLabels ? showItineraryLabel : roomForLabels && nonLandmarkCount <= 5)) ||
              (isPoi && Boolean(first.saved) && !isSubtleSaved && roomForLabels && nonLandmarkCount <= 8))
              ? first.title
              : "";
          button.title = clustered
            ? `${group.length} places`
            : occurrenceCount > 1
              ? `${first.title} (${occurrenceCount} visits)`
              : first.title;

          const renderSignature = clustered
            ? `cluster:${group.length}:${group.every((item) => item.saved) ? "saved" : "mix"}`
            : useTeardropPoi
              ? `teardrop:${first.poiSymbol ?? ""}:${first.saved ? 1 : 0}`
              : useMedallion
                ? `medallion:${hasPhoto ? first.imageUrl : `icon:${first.poiSymbol ?? ""}`}:${isLandmark ? "landmark" : isPoi ? "poi" : "stop"}:${first.label}:${first.overflowCount ?? 0}:${hasSavedHeart ? 1 : 0}:${hasScheduledVisits ? 1 : 0}:${hasMultiDayRing ? first.dayColors?.join(",") : ""}`
                : `circle:${first.label}:${first.overflowCount ?? 0}:${hasSavedHeart ? 1 : 0}`;

          if (button.dataset.renderSignature !== renderSignature) {
            button.dataset.renderSignature = renderSignature;
            if (clustered) {
              const countSpan = document.createElement("span");
              countSpan.className = "map-marker-cluster-count";
              countSpan.textContent = String(group.length);
              if (group.every((item) => item.saved)) {
                button.replaceChildren(countSpan, buildHeartBadge(true));
              } else {
                button.replaceChildren(countSpan);
              }
            } else if (useTeardropPoi) {
              button.replaceChildren(buildPoiPinSvg(first.poiSymbol, Boolean(first.saved)));
            } else if (useMedallion) {
              const frame = document.createElement("span");
              frame.className = "map-marker-frame";
              if (hasPhoto && first.imageUrl) {
                const photoUrl = first.imageUrl;
                const img = document.createElement("img");
                img.className = "map-marker-photo";
                img.src = photoUrl;
                img.alt = "";
                img.decoding = "async";
                img.referrerPolicy = "no-referrer";
                img.addEventListener("error", () => {
                  failedPhotoUrls.add(photoUrl);
                  delete button.dataset.renderSignature;
                  redrawPins();
                });
                frame.appendChild(img);
              } else if (!isPoi && !isLandmark && hasMultiDayRing) {
                const labelDisc = document.createElement("span");
                labelDisc.className = "map-marker-multi-disc";
                labelDisc.textContent = first.label;
                frame.appendChild(labelDisc);
              } else {
                const iconDisc = document.createElement("span");
                iconDisc.className = "map-marker-icon-disc";
                iconDisc.appendChild(buildMedallionGlyphSvg(first.poiSymbol));
                frame.appendChild(iconDisc);
              }

              const children: HTMLElement[] = [frame];
              if (isLandmark) {
                // Clean landmark medallion with no stop/heart overlay badges.
              } else if (isPoi) {
                if (hasSavedHeart) {
                  children.push(buildHeartBadge(false));
                }
                if (hasScheduledVisits) {
                  children.push(buildStopBadge(first.label, first.overflowCount, "bottom-right"));
                }
              } else {
                if (hasPhoto) {
                  children.push(buildStopBadge(first.label, first.overflowCount, "top-right"));
                } else if (first.overflowCount && first.overflowCount > 0) {
                  const extra = document.createElement("span");
                  extra.className = "map-marker-badge-group";
                  extra.setAttribute("aria-hidden", "true");
                  const plus = document.createElement("span");
                  plus.className = "map-marker-badge map-marker-badge--overflow";
                  plus.textContent = `+${first.overflowCount}`;
                  extra.appendChild(plus);
                  children.push(extra);
                }
                if (hasSavedHeart) {
                  children.push(buildHeartBadge(true));
                }
              }
              button.replaceChildren(...children);
            } else {
              const children: Array<Node> = [document.createTextNode(first.label)];
              if (first.overflowCount && first.overflowCount > 0) {
                const extra = document.createElement("span");
                extra.className = "map-marker-badge-group";
                extra.setAttribute("aria-hidden", "true");
                const plus = document.createElement("span");
                plus.className = "map-marker-badge map-marker-badge--overflow";
                plus.textContent = `+${first.overflowCount}`;
                extra.appendChild(plus);
                children.push(extra);
              }
              if (hasSavedHeart) {
                children.push(buildHeartBadge(true));
              }
              button.replaceChildren(...children);
            }
          }
        }
        for (const [key, marker] of markers) {
          if (!desired.has(key)) {
            marker.remove();
            markers.delete(key);
          }
        }
      }

      active.on("load", () => {
        window.clearTimeout(deadline);
        loaded = true;
        active.addSource(lineSource, { type: "geojson", data: stateRef.current.lines });
        for (const casing of [true, false]) {
          active.addLayer({
            id: `${lineSource}-${casing ? "casing" : "routed"}`,
            source: lineSource,
            type: "line",
            layout: { "line-cap": "round", "line-join": "round" },
            paint: {
              "line-color": ["get", casing ? "casing" : "color"],
              "line-width": casing ? 6.5 : 4,
              "line-offset": ["get", "offset"],
              "line-dasharray": ["case", ["boolean", ["get", "dashed"], false], ["literal", [1.5, 1.6]], ["literal", [1, 0]]],
            },
          });
        }
        redrawRef.current = redrawPins;
        let lastMaxPitch = initialMaxPitch;
        let easingTo3D = false;
        let syncingPitch = false;
        const syncPitchLimit = (zoom = active.getZoom(), force = false) => {
          if (easingTo3D) return;
          const nextMaxPitch = maxPitchForZoom(zoom, maxMapPitch);
          if (nextMaxPitch === lastMaxPitch) return;
          // Avoid redundant synchronous setMaxPitch() updates during fast scrolls unless
          // an active 3D tilt needs to be flattened or full pitch is being restored once.
          if (!force && active.getPitch() <= nextMaxPitch && nextMaxPitch < maxMapPitch) return;
          lastMaxPitch = nextMaxPitch;
          syncingPitch = true;
          try {
            active.setMaxPitch(nextMaxPitch);
          } finally {
            syncingPitch = false;
          }
        };
        unlockPitchFor3DRef.current = () => {
          easingTo3D = true;
          if (lastMaxPitch !== maxMapPitch) {
            lastMaxPitch = maxMapPitch;
            syncingPitch = true;
            try {
              active.setMaxPitch(maxMapPitch);
            } finally {
              syncingPitch = false;
            }
          }
        };
        let lastReportedPitch = -1;
        let lastReportedBearing = Number.NaN;
        const reportCameraView = () => {
          const pitch = Math.round(active.getPitch());
          const bearing = Math.round(active.getBearing());
          if (pitch !== lastReportedPitch || bearing !== lastReportedBearing) {
            lastReportedPitch = pitch;
            lastReportedBearing = bearing;
            stateRef.current.onCameraViewChange?.({ pitch, bearing });
          }
        };
        const syncCameraState = () => {
          const center = active.getCenter().wrap();
          const point = normalizedPoint(center.lng, center.lat);
          const zoom = Number(active.getZoom().toFixed(3));
          const pitch = Number(active.getPitch().toFixed(1));
          const bearing = Number(active.getBearing().toFixed(1));
          setCameraState({
            center: point.join(","),
            zoom,
            pitch,
            bearing,
          });
          const snapshot: MapCameraSnapshot = { center: point, zoom, pitch, bearing };
          cameraRef.current = snapshot;
          stateRef.current.onCameraSnapshotChange?.(snapshot);
          reportCameraView();
        };
        let lastViewportKey = "";
        const scheduleLandmarkReport = () => {
          window.clearTimeout(landmarkTimer);
          landmarkTimer = window.setTimeout(() => {
            if (disposed || !loaded) return;
            const {
              onVisibleLandmarksChange,
              onViewportChange,
              cameraPadding: activePadding,
              basemapAttribution: activeAttribution,
            } = stateRef.current;
            if (onVisibleLandmarksChange) {
              onVisibleLandmarksChange(
                queryVisibleLandmarks(
                  active,
                  activePadding ?? defaultPadding,
                  activeAttribution,
                ),
              );
            }
            if (onViewportChange) {
              const b = active.getBounds();
              const zoom = Number(active.getZoom().toFixed(2));
              const bounds: MapBounds = {
                west: Number(b.getWest().toFixed(4)),
                south: Number(b.getSouth().toFixed(4)),
                east: Number(b.getEast().toFixed(4)),
                north: Number(b.getNorth().toFixed(4)),
              };
              const viewportKey = `${bounds.west.toFixed(3)},${bounds.south.toFixed(3)},${bounds.east.toFixed(3)},${bounds.north.toFixed(3)}:${zoom.toFixed(1)}`;
              if (viewportKey !== lastViewportKey) {
                lastViewportKey = viewportKey;
                onViewportChange({ bounds, zoom });
              }
            }
          }, 260);
        };
        active.on("zoom", () => syncPitchLimit());
        active.on("pitch", reportCameraView);
        active.on("rotate", reportCameraView);
        active.on("moveend", () => {
          if (syncingPitch) return;
          if (easingTo3D) {
            easingTo3D = false;
          }
          syncPitchLimit(active.getZoom(), true);
          redrawPins();
          syncCameraState();
          scheduleLandmarkReport();
        });
        active.on("idle", scheduleLandmarkReport);
        syncPitchLimit(active.getZoom(), true);
        syncCameraState();
        scheduleLandmarkReport();
        let lastWidth = active.getCanvas().clientWidth;
        resize = new ResizeObserver(() => {
          active.resize();
          const nextMinZoom = computeGlobeMinZoom(containerRef.current);
          active.setMinZoom(nextMinZoom);
          if (active.getZoom() < nextMinZoom) {
            active.setZoom(nextMinZoom);
          }
          const width = active.getCanvas().clientWidth;
          const state = stateRef.current;
          if (width > 0 && width < lastWidth && !state.selected && !state.focus && !state.pinMode) {
            fit(active, mapExtent(state), state.cameraPadding ?? defaultPadding);
          }
          lastWidth = width;
        });
        if (containerRef.current) resize.observe(containerRef.current);
        setPhase("ready");
      });
    }).catch(fail);

    return () => {
      disposed = true;
      window.clearTimeout(deadline);
      clearMap();
    };
  }, [styleUrl, appearance]);

  useEffect(() => {
    if (!controlsRef) return;
    if (phase !== "ready" || !mapRef.current) {
      controlsRef.current = null;
      return;
    }
    controlsRef.current = {
      fitPins: () => {
        if (mapRef.current) {
          fit(mapRef.current, mapExtent(stateRef.current, false), stateRef.current.cameraPadding ?? defaultPadding);
        }
      },
      fitAllPins: () => {
        if (mapRef.current) {
          fit(mapRef.current, mapExtent(stateRef.current, true), stateRef.current.cameraPadding ?? defaultPadding);
        }
      },
      getCenter: () => {
        const center = mapRef.current?.getCenter().wrap();
        return center ? normalizedPoint(center.lng, center.lat) : null;
      },
      getBounds: () => {
        const bounds = mapRef.current?.getBounds();
        return bounds ? { west: bounds.getWest(), south: bounds.getSouth(), east: bounds.getEast(), north: bounds.getNorth() } : null;
      },
      zoomIn: () => {
        mapRef.current?.zoomIn({ duration: prefersReducedMotion() ? 0 : 180 });
      },
      zoomOut: () => {
        mapRef.current?.zoomOut({ duration: prefersReducedMotion() ? 0 : 180 });
      },
      toggle3D: () => {
        const map = mapRef.current;
        if (!map) return;
        const duration = prefersReducedMotion() ? 0 : 260;
        if (map.getPitch() >= 10) {
          map.easeTo({ pitch: 0, bearing: 0, duration });
        } else {
          const zoom = map.getZoom();
          const targetZoom = Math.max(zoom, pitchFlattenStartZoom);
          if (targetZoom > zoom) unlockPitchFor3DRef.current?.();
          map.easeTo({
            ...(targetZoom > zoom ? { zoom: targetZoom } : {}),
            pitch: default3DPitch,
            duration,
          });
        }
      },
      midtown: (close) => {
        const map = mapRef.current;
        if (!map) return;
        if (map.getZoom() < pitchFlattenStartZoom) unlockPitchFor3DRef.current?.();
        map.easeTo({ ...midtownCamera(close), duration: close && !prefersReducedMotion() ? 350 : 0 });
      },
      resetNorth: () => {
        const map = mapRef.current;
        if (!map) return;
        map.easeTo({ bearing: 0, duration: prefersReducedMotion() ? 0 : 220 });
      },
    };
    return () => { controlsRef.current = null; };
  }, [phase, controlsRef]);

  const { top: padTop, bottom: padBottom, left: padLeft, right: padRight } = cameraPadding;
  useEffect(() => {
    const map = mapRef.current;
    if (phase !== "ready" || !map) return;
    const padding = { top: padTop, bottom: padBottom, left: padLeft, right: padRight };
    const current = map.getPadding();
    const movingDivider = current.left !== padLeft && current.top === padTop &&
      current.bottom === padBottom && current.right === padRight;
    if (!movingDivider || prefersReducedMotion()) {
      map.setPadding(padding);
      return;
    }

    // Keep the map's center moving with the panel instead of jumping on click.
    map.easeTo({ padding, duration: 230, easing: (t) => 1 - (1 - t) ** 4 });
    const settlePadding = () => {
      // A pan or Fit pins can interrupt the animation partway through.
      if (map.getPadding().left !== padLeft) map.setPadding(padding);
    };
    map.once("moveend", settlePadding);
    return () => { map.off("moveend", settlePadding); };
  }, [phase, padTop, padBottom, padLeft, padRight]);

  useEffect(() => {
    const map = mapRef.current;
    if (phase !== "ready" || !map) return;
    const state = stateRef.current;
    if (skipNextFitRef.current) {
      skipNextFitRef.current = false;
      restoreCameraRef.current = false;
      if (!state.fitWithPadding) return;
    }
    const padding = state.cameraPadding ?? defaultPadding;
    if (state.fitWithPadding) {
      // Fit against the final panel edges, including when a padding transition just started.
      map.stop();
      map.setPadding(padding);
    }
    fit(map, mapExtent(state), padding, state.fitWithPadding);
  }, [phase, fitKey]);

  useEffect(() => {
    if (phase !== "ready" || !mapRef.current || !focus) return;
    mapRef.current.jumpTo({
      center: focus.point,
      zoom: Math.max(mapRef.current.getZoom(), 16),
      padding: stateRef.current.cameraPadding ?? defaultPadding,
    });
  }, [phase, focus]);

  useEffect(() => {
    if (phase !== "ready") return;
    redrawRef.current?.();
  }, [phase, pins, selected]);

  useEffect(() => {
    if (phase === "ready") mapRef.current?.getSource<GeoJSONSource>(lineSource)?.setData(lines);
  }, [phase, lines]);

  useEffect(() => {
    if (phase === "ready" && pinMode && mapRef.current) {
      mapRef.current.getCanvas().style.cursor = "";
    }
  }, [phase, pinMode]);

  return (
    <div
      className={`map-viewport relative h-[clamp(320px,46vh,560px)] overflow-hidden isolate bg-surface-subtle${pinMode ? " map-viewport--pin" : ""}`}
      data-map-base={appearance?.base}
      data-map-center={cameraState?.center}
      data-map-zoom={cameraState?.zoom}
      data-map-pitch={cameraState?.pitch}
      data-map-bearing={cameraState?.bearing}
    >
      <div className="map-canvas absolute inset-0" ref={containerRef} aria-label="Interactive trip map" />
      {phase !== "ready" && (
        <div className="map-fallback absolute inset-0 flex flex-col items-center justify-center gap-2 p-6 text-center text-text-secondary bg-surface-subtle" role="status">
          {phase === "failed" ? (
            <>
              <span>The map could not load. You can still add places and edit their coordinates.</span>
              <button type="button" className={btnClass("secondary", { compact: true })} onClick={props.onRetry}>Reload map</button>
            </>
          ) : "Loading trip map…"}
        </div>
      )}
      {degraded && phase === "ready" && (
        <p
          className="absolute z-2 bottom-2 left-[var(--map-inset-left,8px)] max-w-[72%] bg-surface border border-solid border-divider rounded-lg text-[0.75rem] px-2 py-1.5 m-0"
          role="status"
        >
          Some map tiles could not load.
        </p>
      )}
      {phase === "ready" && !hideBuiltInActions && (
        <div className="map-camera-actions">
          <button type="button" className={mapGlassOverlayClass} disabled={!pins.length} onClick={() => {
            if (mapRef.current) fit(mapRef.current, mapExtent(stateRef.current), stateRef.current.cameraPadding ?? defaultPadding);
          }}>Fit pins</button>
          {props.onTogglePin && <button type="button" className={mapGlassOverlayClass} aria-pressed={pinMode} onClick={props.onTogglePin}>
            <MapPinIcon size={15} />{pinMode ? "Cancel pin" : "Drop pin"}
          </button>}
          {pinMode && <button type="button" className={mapGlassOverlayClass} onClick={() => {
            const center = mapRef.current?.getCenter().wrap();
            if (center) props.onPin(normalizedPoint(center.lng, center.lat));
          }}>Pin map center</button>}
        </div>
      )}
    </div>
  );
}
