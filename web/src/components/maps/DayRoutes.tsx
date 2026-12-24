import { useId, useState } from "react";
import { isStaleRevisionError, type IllucApiClient } from "../../api/client";
import type { CalculatedRoute, ItineraryStop, MapsConfig, RouteMode, SavedRoute, TripSnapshot } from "../../api/types";
import { formatLocalDatePill, type TripDaySlot } from "../../lib/dates";
import { coordinates, mapError, routeKey, routeModes, travelSummary, useMapRequest } from "../../lib/maps";
import { ConfirmDialog } from "../ConfirmDialog";
import { Modal } from "../Modal";
import { Attribution } from "./Attribution";

export type TripWrite = (request: () => Promise<TripSnapshot>, message: string) => Promise<boolean>;

export interface RouteState {
  key: string;
  route?: CalculatedRoute;
  preview?: CalculatedRoute;
  previewRevision?: number;
  error?: string;
  message?: string;
}

function safeOrder(stops: ItineraryStop[], order: number[]): string[] | null {
  if (order.length !== stops.length || new Set(order).size !== stops.length) return null;
  let anchor = 0;
  for (const [index, stop] of stops.entries()) {
    if (index !== 0 && index !== stops.length - 1 && !stop.start && !stop.end && !stop.bookings.length) continue;
    if (order[index] !== index || order.slice(anchor + 1, index).some((item) => item <= anchor || item >= index)) return null;
    anchor = index;
  }
  return order.map((index) => stops[index]!.id);
}

export function DayRoutes({
  api, capabilities, snapshot, day, mode, onMode, calculated, onCalculated, route, saved, busy,
  online, canEdit = true, write, onConflict, feedback,
}: {
  api: IllucApiClient;
  capabilities?: MapsConfig["capabilities"];
  snapshot: TripSnapshot;
  day?: TripDaySlot;
  mode: RouteMode;
  onMode: (mode: RouteMode) => void;
  calculated?: RouteState;
  onCalculated: (state?: RouteState) => void;
  route?: CalculatedRoute;
  saved?: SavedRoute;
  busy: boolean;
  online: boolean;
  canEdit?: boolean;
  feedback?: React.ReactNode;
  write: TripWrite;
  onConflict: () => void;
}) {
  const request = useMapRequest();
  const fieldId = useId();
  const [routeName, setRouteName] = useState("");
  const [showSave, setShowSave] = useState(false);
  const [confirm, setConfirm] = useState(false);
  const [calculating, setCalculating] = useState(false);
  const key = routeKey(day, mode);
  const current = calculated?.key === key ? calculated : undefined;
  const stops = day?.stops ?? [];
  const preview = current?.previewRevision === snapshot.trip.revision ? current?.preview : undefined;
  const order = preview && safeOrder(stops, preview.order);
  const canRoute = Boolean(day && stops.length >= 2 && stops.length <= 12 && stops.every((stop) => coordinates(stop.location)));
  const canRequest = canRoute && online && !calculating && !busy && capabilities?.routing;

  function payload(optimize: boolean) {
    return {
      tripId: snapshot.trip.id,
      expectedRevision: snapshot.trip.revision,
      mode,
      waypoints: stops.map((stop) => ({ stopId: stop.id, fixed: false })),
      optimize,
    };
  }

  function calculate(optimize: boolean) {
    setConfirm(false);
    onCalculated({ key, route: current?.route });
    setCalculating(true);
    void request.run(
      (signal) => api.calculateRoute(payload(optimize), signal),
      (result) => {
        setCalculating(false);
        onCalculated({
          key, route: result.route,
          preview: result.optimizationPreview,
          previewRevision: result.tripRevision ?? snapshot.trip.revision,
          message: optimize && !result.optimizationPreview ? "No faster order was found for these stops." : undefined,
        });
      },
      (error) => {
        setCalculating(false);
        if (isStaleRevisionError(error)) onConflict();
        onCalculated({ key, route: current?.route, error: mapError(error) });
      },
    );
  }

  return (
    <section className="map-panel" aria-label="Day route">
      <div className="map-panel-heading">
        <h3>Day route</h3>
        {day && <span>{formatLocalDatePill(day.date).monthDay}</span>}
      </div>
      {!day ? <p className="field-hint">Choose a day to see its travel legs.</p> : (
        <>
          <div className="map-segments" role="group" aria-label="Route mode">
            {(Object.keys(routeModes) as RouteMode[]).map((value) => (
              <button type="button" key={value} aria-pressed={value === mode} onClick={() => {
                if (value === mode) return;
                request.cancel();
                setCalculating(false);
                onCalculated(undefined);
                setConfirm(false);
                setShowSave(false);
                onMode(value);
              }}>{routeModes[value]}</button>
            ))}
          </div>
          {!canRoute && <p className="field-hint">Add a location to each of 2 to 12 stops to calculate a route.</p>}
          {canRoute && !capabilities?.routing && !route && <p className="field-hint">Routing is unavailable on this server.</p>}
          {route && (
            <>
              <div className="route-summary">
                <strong>{travelSummary(route)}</strong>
                <span>{saved ? `Saved route · ${saved.name}` : "In itinerary order"}</span>
              </div>
              <ol className="route-legs">
                {route.legs.map((leg) => (
                  <li key={`${leg.fromIndex}-${leg.toIndex}`}>
                    <span>{stops[leg.fromIndex]?.title} → {stops[leg.toIndex]?.title}</span>
                    <strong>{travelSummary(leg)}</strong>
                  </li>
                ))}
              </ol>
              <Attribution labels={route.attribution} />
            </>
          )}
          {capabilities?.routing && canRoute && (
            <div className="map-action-row">
              {!route && <button className="btn btn-primary btn-compact" type="button" disabled={!canRequest} onClick={() => calculate(false)}>Calculate route</button>}
              {canEdit && route && !saved && capabilities.savedRoutes && <button className="btn btn-secondary btn-compact" type="button" disabled={!canRequest} onClick={() => {
                setRouteName(`${formatLocalDatePill(day.date).monthDay} · ${routeModes[mode]}`);
                setShowSave(true);
              }}>Save route</button>}
              {capabilities.optimizationPreview && stops.length >= 4 && (
                <button className="btn btn-secondary btn-compact" type="button" disabled={!canRequest} onClick={() => calculate(true)}>Preview faster order</button>
              )}
            </div>
          )}
          {calculating && <p className="field-hint" role="status">Calculating route…</p>}
          {current?.message && <p className="field-hint" role="status">{current.message}</p>}
          {current?.error && <p className="field-error" role="alert">{current.error}</p>}
          {preview && order && (
            <div className="route-preview">
              <strong>Suggested order · {travelSummary(preview)}</strong>
              <p className="field-hint">Timed and booked stops stay in place. Check that the travel times fit your schedule.</p>
              <ol>{preview.order.map((index) => <li key={index}>{stops[index]?.title}</li>)}</ol>
              <Attribution labels={preview.attribution} />
              <div className="map-action-row">
                {canEdit && (
                  <button className="btn btn-primary btn-compact" type="button" disabled={busy || !online} onClick={() => setConfirm(true)}>Use suggested order</button>
                )}
                <button className="btn btn-secondary btn-compact" type="button" onClick={() => onCalculated({ key, route })}>Dismiss</button>
              </div>
            </div>
          )}
          {confirm && order && (
            <ConfirmDialog title="Apply suggested order?" message="Your stops will be reordered for this day. Bookings and scheduled times stay as entered."
              confirmLabel="Apply order" busy={busy} onCancel={() => setConfirm(false)}
              onConfirm={() => void write(
                () => api.reorderDayStops(snapshot.trip.id, {
                  expectedRevision: snapshot.trip.revision, dayDate: day.date, stopIds: order,
                }),
                "Applied the suggested order.",
              ).then((saved) => {
                setConfirm(false);
                if (saved) onCalculated(undefined);
              })}
            />
          )}
          {showSave && route && (
            <Modal title="Save day route" subtitle="Save a reusable copy of the ordered geometry." onClose={() => { if (!busy) setShowSave(false); }}>
              <form className="form-stack" onSubmit={(event) => {
                event.preventDefault();
                if (!routeName.trim() || !canRequest) return;
                void write(
                  async () => (await api.saveRoute(snapshot.trip.id, {
                    name: routeName.trim(), expectedRevision: snapshot.trip.revision, route: payload(false),
                  })).snapshot,
                  "Route saved.",
                ).then((saved) => { if (saved) { setShowSave(false); onCalculated(undefined); } });
              }}>
                {feedback}
                <div className="field">
                  <label className="field-label" htmlFor={fieldId}>Route name</label>
                  <input id={fieldId} className="input" value={routeName} onChange={(event) => setRouteName(event.target.value)} required maxLength={200} />
                  <p className="field-hint">Saving calculates the route again using the current stop locations.</p>
                </div>
                <button className="btn btn-primary" type="submit" disabled={!routeName.trim() || !canRequest}>Save named route</button>
              </form>
            </Modal>
          )}
        </>
      )}
    </section>
  );
}
