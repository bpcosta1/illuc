import { useEffect, useRef, useState, type MutableRefObject } from "react";
import type { FeatureCollection, LineString } from "geojson";
import type { GeoJSONSource, Map as LibreMap, Marker as LibreMarker } from "maplibre-gl";
import "maplibre-gl/dist/maplibre-gl.css";
import workerUrl from "maplibre-gl/dist/maplibre-gl-worker.mjs?worker&url";
import { MapPinIcon } from "../Icons";
import type { PinnedLocation } from "../../api/types";
import { pinExtent, type Coordinates, type MapBounds } from "../../lib/maps";
import { extractMapPoi } from "../../lib/mapPoi";

export interface MapPin {
  id: string;
  title: string;
  position: Coordinates;
  label: string;
  color: string;
}

export interface CameraPadding {
  top: number;
  bottom: number;
  left: number;
  right: number;
}

export interface MapCanvasControls {
  fitPins: () => void;
  getCenter: () => Coordinates | null;
}

export type MapLines = FeatureCollection<LineString, { color: string; dashed: boolean }>;

interface MapCanvasProps {
  styleUrl: string;
  pins: MapPin[];
  lines: MapLines;
  selected?: string;
  focus?: { point: Coordinates };
  fitKey: string;
  initialCenter?: Coordinates | null;
  cameraPadding?: CameraPadding;
  pinMode: boolean;
  selectPoiInPinMode?: boolean;
  basemapAttribution?: string[];
  hideBuiltInActions?: boolean;
  controlsRef?: MutableRefObject<MapCanvasControls | null>;
  onPhaseChange?: (phase: "loading" | "ready" | "failed") => void;
  onTogglePin?: () => void;
  onPin: (point: Coordinates) => void;
  onSelect: (id: string) => void;
  onSelectMapPoi?: (location: PinnedLocation) => void;
  onBackgroundClick?: () => void;
  onViewport: (bounds: MapBounds | null) => void;
  onRetry: () => void;
}

const lineSource = "illuc-itinerary-lines";
const defaultPadding: CameraPadding = { top: 84, bottom: 56, left: 52, right: 52 };

function fit(map: LibreMap, points: Coordinates[], padding: CameraPadding) {
  if (!points.length) return;
  const extent = pinExtent(points);
  if (extent[0][0] === extent[1][0] && extent[0][1] === extent[1][1]) {
    map.jumpTo({ center: points[0], zoom: 14, padding });
  } else {
    map.fitBounds(extent, { padding, maxZoom: 15, duration: 0 });
  }
}

function mapExtent({ pins, lines }: MapCanvasProps) {
  const points = pins.map((pin) => pin.position);
  for (const feature of lines.features) {
    if (feature.properties.dashed) continue;
    for (const [longitude, latitude] of feature.geometry.coordinates) {
      if (longitude !== undefined && latitude !== undefined) points.push([longitude, latitude]);
    }
  }
  return points;
}

function normalizedPoint(lng: number, lat: number): Coordinates {
  return [Number(lng.toFixed(7)), Number(lat.toFixed(7))];
}

export function MapCanvas(props: MapCanvasProps) {
  const {
    styleUrl, fitKey, focus, selected, lines, pins, pinMode,
    cameraPadding = defaultPadding, hideBuiltInActions = false, controlsRef, onPhaseChange,
  } = props;
  const containerRef = useRef<HTMLDivElement>(null);
  const stateRef = useRef(props);
  const mapRef = useRef<LibreMap | null>(null);
  const redrawRef = useRef<(() => void) | null>(null);
  const [phase, setPhase] = useState<"loading" | "ready" | "failed">("loading");
  const [degraded, setDegraded] = useState(false);

  useEffect(() => { stateRef.current = props; }, [props]);
  useEffect(() => { onPhaseChange?.(phase); }, [phase, onPhaseChange]);

  useEffect(() => {
    let disposed = false;
    let loaded = false;
    let failed = false;
    let map: LibreMap | undefined;
    let resize: ResizeObserver | undefined;
    const markers = new Map<string, LibreMarker>();

    function clearMap() {
      resize?.disconnect();
      for (const marker of markers.values()) marker.remove();
      markers.clear();
      map?.remove();
      map = undefined;
      mapRef.current = null;
      redrawRef.current = null;
    }

    function fail() {
      if (disposed || failed) return;
      failed = true;
      window.clearTimeout(deadline);
      clearMap();
      stateRef.current.onViewport(null);
      setPhase("failed");
    }

    const deadline = window.setTimeout(fail, 15_000);
    void import("maplibre-gl").then(({ Map, Marker, NavigationControl, AttributionControl, setWorkerUrl }) => {
      if (disposed || failed || !containerRef.current) return;
      setWorkerUrl(workerUrl);
      const { pins, initialCenter } = stateRef.current;
      const active = new Map({
        container: containerRef.current,
        style: styleUrl,
        center: pins[0]?.position ?? initialCenter ?? [0, 20],
        zoom: pins.length ? 13 : initialCenter ? 12 : 2,
        maxPitch: 0,
        dragRotate: false,
        attributionControl: false,
        scrollZoom: true,
        maxZoom: 19,
      });
      map = active;
      mapRef.current = active;
      active.addControl(new NavigationControl({ showCompass: false }), "top-right");
      active.addControl(new AttributionControl({ compact: false }), "bottom-right");
      active.on("error", () => {
        if (!loaded) queueMicrotask(fail);
        else setDegraded(true);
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
              onSelectMapPoi(poi);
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
          onSelectMapPoi?.(poi);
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
        const { pins, selected } = stateRef.current;
        const bounds = active.getBounds();
        const center = active.getCenter();
        const canvas = active.getCanvas();
        const groups = new globalThis.Map<string, MapPin[]>();
        for (const pin of pins) {
          const [lng, lat] = pin.position;
          const nearbyLng = lng + Math.round((center.lng - lng) / 360) * 360;
          const pixel = active.project([nearbyLng, lat]);
          if (pixel.x < -72 || pixel.y < -72 || pixel.x > canvas.clientWidth + 72 || pixel.y > canvas.clientHeight + 72) {
            if (pin.id !== selected) continue;
          }
          const groupId = active.getZoom() < 16 && pin.id !== selected
            ? `cell-${Math.round(pixel.x / 44)}-${Math.round(pixel.y / 44)}`
            : `pin-${pin.id}`;
          const group = groups.get(groupId);
          if (group) group.push(pin);
          else groups.set(groupId, [pin]);
        }

        const desired = new Set<string>();
        const stack = new globalThis.Map<string, number>();
        for (const group of groups.values()) {
          const first = group[0]!;
          const clustered = group.length > 1;
          const key = clustered ? group.map((pin) => pin.id).join("|") : first.id;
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
            marker = new Marker({ element: button }).setLngLat(first.position).addTo(active);
            markers.set(key, marker);
          }
          const button = marker.getElement();
          marker.setLngLat(first.position).setOffset([offset * 30, 0]);
          button.classList.add("map-marker");
          button.tabIndex = first.id.startsWith("archive:") ? -1 : 0;
          button.setAttribute("aria-disabled", String(first.id.startsWith("archive:")));
          button.classList.toggle("map-marker--cluster", clustered);
          button.classList.toggle("map-marker--selected", first.id === selected);
          button.style.setProperty("--pin-color", first.color);
          button.setAttribute("aria-label", clustered ? `Zoom to ${group.length} places` : `Map pin for ${first.title}`);
          if (!clustered) button.setAttribute("aria-pressed", String(first.id === selected));
          button.title = clustered ? `${group.length} places` : first.title;
          const label = clustered ? String(group.length) : first.label;
          if (button.textContent !== label) button.textContent = label;
        }
        for (const [key, marker] of markers) {
          if (!desired.has(key)) {
            marker.remove();
            markers.delete(key);
          }
        }
        stateRef.current.onViewport({
          west: bounds.getWest(),
          south: Math.max(-90, bounds.getSouth()),
          east: bounds.getEast(),
          north: Math.min(90, bounds.getNorth()),
        });
      }

      active.on("load", () => {
        window.clearTimeout(deadline);
        loaded = true;
        active.addSource(lineSource, { type: "geojson", data: stateRef.current.lines });
        for (const dashed of [false, true]) {
          active.addLayer({
            id: `${lineSource}-${dashed ? "direct" : "routed"}`,
            source: lineSource,
            type: "line",
            filter: ["==", ["get", "dashed"], dashed],
            layout: { "line-cap": "round", "line-join": "round" },
            paint: {
              "line-color": ["get", "color"],
              "line-width": dashed ? 3 : 5,
              "line-opacity": dashed ? 0.8 : 0.95,
              ...(dashed ? { "line-dasharray": [1.5, 2.5] } : {}),
            },
          });
        }
        redrawRef.current = redrawPins;
        active.on("moveend", redrawPins);
        resize = new ResizeObserver(() => active.resize());
        if (containerRef.current) resize.observe(containerRef.current);
        setPhase("ready");
      });
    }).catch(fail);

    return () => {
      disposed = true;
      window.clearTimeout(deadline);
      clearMap();
    };
  }, [styleUrl]);

  useEffect(() => {
    if (!controlsRef) return;
    if (phase !== "ready" || !mapRef.current) {
      controlsRef.current = null;
      return;
    }
    controlsRef.current = {
      fitPins: () => {
        if (mapRef.current) {
          fit(mapRef.current, mapExtent(stateRef.current), stateRef.current.cameraPadding ?? defaultPadding);
        }
      },
      getCenter: () => {
        const center = mapRef.current?.getCenter().wrap();
        return center ? normalizedPoint(center.lng, center.lat) : null;
      },
    };
    return () => { controlsRef.current = null; };
  }, [phase, controlsRef]);

  const { top: padTop, bottom: padBottom, left: padLeft, right: padRight } = cameraPadding;
  useEffect(() => {
    const map = mapRef.current;
    if (phase !== "ready" || !map) return;
    map.setPadding({ top: padTop, bottom: padBottom, left: padLeft, right: padRight });
  }, [phase, padTop, padBottom, padLeft, padRight]);

  useEffect(() => {
    const map = mapRef.current;
    if (phase !== "ready" || !map) return;
    fit(map, mapExtent(stateRef.current), stateRef.current.cameraPadding ?? defaultPadding);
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
    <div className={`map-viewport ${pinMode ? "map-viewport--pin" : ""}`}>
      <div className="map-canvas" ref={containerRef} aria-label="Interactive trip map" />
      {phase !== "ready" && (
        <div className="map-fallback" role="status">
          {phase === "failed" ? (
            <>
              <span>The map could not load. You can still add places and edit their coordinates.</span>
              <button type="button" className="btn btn-secondary btn-compact" onClick={props.onRetry}>Reload map</button>
            </>
          ) : "Loading trip map…"}
        </div>
      )}
      {degraded && phase === "ready" && <p className="map-source-warning" role="status">Some map tiles could not load.</p>}
      {phase === "ready" && !hideBuiltInActions && (
        <div className="map-camera-actions">
          <button type="button" className="map-glass" disabled={!pins.length} onClick={() => {
            if (mapRef.current) fit(mapRef.current, mapExtent(stateRef.current), stateRef.current.cameraPadding ?? defaultPadding);
          }}>Fit pins</button>
          {props.onTogglePin && <button type="button" className="map-glass" aria-pressed={pinMode} onClick={props.onTogglePin}>
            <MapPinIcon size={15} />{pinMode ? "Cancel pin" : "Drop pin"}
          </button>}
          {pinMode && <button type="button" className="map-glass" onClick={() => {
            const center = mapRef.current?.getCenter().wrap();
            if (center) props.onPin(normalizedPoint(center.lng, center.lat));
          }}>Pin map center</button>}
        </div>
      )}
    </div>
  );
}
