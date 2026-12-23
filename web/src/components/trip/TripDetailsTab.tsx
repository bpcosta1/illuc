import type { MapsConfig, TripSnapshot } from "../../api/types";
import { computeTripDayCount, formatDateRange } from "../../lib/dates";
import { routeModes, travelSummary } from "../../lib/maps";
import { formatTimeZoneFriendly } from "../../lib/timezones";
import {
  CalendarIcon,
  EditIcon,
  GlobeIcon,
  MapPinIcon,
  RouteIcon,
  TrashIcon,
} from "../Icons";
import { Attribution } from "../maps/Attribution";

interface TripDetailsTabProps {
  snapshot: TripSnapshot;
  totalStops: number;
  mapsConfig?: MapsConfig;
  basemap: boolean;
  onToggleBasemap: () => void;
  onEditTrip: () => void;
  onDeleteTrip: () => void;
  onOpenPlan: () => void;
}

export function TripDetailsTab({
  snapshot,
  totalStops,
  mapsConfig,
  basemap,
  onToggleBasemap,
  onEditTrip,
  onDeleteTrip,
  onOpenPlan,
}: TripDetailsTabProps) {
  const { trip } = snapshot;
  const dayCount = computeTripDayCount(trip.startDate, trip.endDate);
  const savedRoutes = snapshot.savedRoutes ?? [];
  const savedPlaces = snapshot.savedPlaces ?? [];
  const usableStyle = mapsConfig?.style.mode !== "disabled" && Boolean(mapsConfig?.style.url);

  return (
    <div className="container trip-tab-page" aria-label="Trip details view">
      <div className="trip-tab-toolbar">
        <div>
          <h2 className="section-title">Trip details</h2>
          <p className="meta-text tabular">Revision {trip.revision}</p>
        </div>
        <div className="trip-details-actions">
          <button type="button" className="btn btn-secondary btn-compact" onClick={onEditTrip}>
            <EditIcon size={16} />
            <span>Edit trip</span>
          </button>
          <button
            type="button"
            className="btn btn-ghost-danger btn-compact"
            aria-label="Delete"
            onClick={onDeleteTrip}
          >
            <TrashIcon size={16} />
            <span>Delete</span>
          </button>
        </div>
      </div>

      <div className="details-grid">
        <section className="details-card">
          <h3 className="details-card-title">Overview</h3>
          <dl className="details-list">
            <div className="details-row">
              <dt>
                <CalendarIcon size={15} />
                <span>Dates</span>
              </dt>
              <dd className="tabular">
                {formatDateRange(trip.startDate, trip.endDate)}
                {dayCount ? ` (${dayCount} ${dayCount === 1 ? "day" : "days"})` : ""}
              </dd>
            </div>
            <div className="details-row">
              <dt>
                <MapPinIcon size={15} />
                <span>Planned stops</span>
              </dt>
              <dd className="tabular">
                {totalStops} {totalStops === 1 ? "stop" : "stops"} · {savedPlaces.length} saved{" "}
                {savedPlaces.length === 1 ? "place" : "places"}
              </dd>
            </div>
            <div className="details-row">
              <dt>
                <GlobeIcon size={15} />
                <span>Home time zone</span>
              </dt>
              <dd title={trip.homeTimeZone ?? undefined}>
                {trip.homeTimeZone
                  ? `${formatTimeZoneFriendly(trip.homeTimeZone)} (${trip.homeTimeZone})`
                  : "Not set"}
              </dd>
            </div>
          </dl>

          <div className="details-notes">
            <h4>Notes &amp; description</h4>
            {trip.description ? (
              <p className="details-notes-text">{trip.description}</p>
            ) : (
              <p className="muted-copy">No trip notes yet. Use Edit trip to add an overview.</p>
            )}
          </div>
        </section>

        <section className="details-card">
          <h3 className="details-card-title">Destination</h3>
          {trip.destination ? (
            <div className="details-destination">
              <strong>{trip.destination.name}</strong>
              {trip.destination.address && (
                <p className="muted-copy">{trip.destination.address}</p>
              )}
              <p className="meta-text tabular">
                {trip.destination.latitude.toFixed(5)}, {trip.destination.longitude.toFixed(5)}
              </p>
              <Attribution labels={trip.destination.metadata?.attribution} />
            </div>
          ) : (
            <p className="muted-copy">
              No destination pin set. Choose a destination in Edit trip to center the map on open.
            </p>
          )}
        </section>

        <section className="details-card">
          <div className="details-card-head">
            <h3 className="details-card-title">Saved routes</h3>
            <span className="meta-text tabular">{savedRoutes.length}</span>
          </div>
          {savedRoutes.length === 0 ? (
            <p className="muted-copy">
              No saved routes yet. Calculate and save a day route in the Plan workspace.
            </p>
          ) : (
            <ul className="saved-map-list">
              {savedRoutes.map((saved) => (
                <li key={saved.id}>
                  <strong>{saved.name}</strong>
                  <p className="field-hint">
                    {routeModes[saved.mode]} · {travelSummary(saved.route)}
                  </p>
                  <Attribution labels={saved.route.attribution} />
                </li>
              ))}
            </ul>
          )}
          <div className="map-action-row">
            <button type="button" className="btn btn-secondary btn-compact" onClick={onOpenPlan}>
              <RouteIcon size={15} />
              <span>Open in Plan</span>
            </button>
          </div>
        </section>

        <section className="details-card">
          <h3 className="details-card-title">Map privacy &amp; basemap</h3>
          <p className="muted-copy">
            Basemap requests share your IP address and visible map area with the tile host.
            Searches share your query or area with the configured provider. Routing shares stop
            coordinates.
          </p>
          {usableStyle ? (
            <div className="map-action-row">
              <button
                type="button"
                className="btn btn-secondary btn-compact"
                onClick={onToggleBasemap}
              >
                {basemap ? "Hide basemap" : "Show basemap"}
              </button>
            </div>
          ) : (
            <p className="meta-text">Basemap is disabled on this server.</p>
          )}
        </section>
      </div>
    </div>
  );
}
