import { useMemo } from "react";
import type {
  ItineraryStop,
  MapsConfig,
  PinnedLocation,
  PlaceEnrichment,
  RouteMode,
  SavedPlace,
  TripBooking,
  TripSnapshot,
} from "../../../api/types";
import {
  buildDayContinuations,
  formatStopSchedule,
  type TripDaySlot,
} from "../../../lib/dates";
import { resolveDayOrigin } from "../../../lib/dayOrigin";
import { nearbyDistanceMeters } from "../../../lib/mapDayComparison";
import { findMatchingSavedPlaceForStop } from "../../../lib/mapPinLayout";
import type { PoiVisual } from "../../../lib/mapPoi";
import {
  buildDirectionsHandoff,
  coordinates,
  resolvePrecedingOriginForStop,
} from "../../../lib/maps";
import {
  findPlannedMatchesForPlace,
  formatPlannedDayBadge,
} from "../../../lib/savedPlaces";
import { useTheme } from "../../../lib/theme";
import type { TravelLeg } from "../../../lib/useDayTravel";
import type { MapPin } from "../../maps/MapCanvas";

interface UsePlanInspectorDataProps {
  selectedStop: ItineraryStop | undefined;
  pins: MapPin[];
  savedPlaces: SavedPlace[];
  stopEnrichmentCache: Record<string, PlaceEnrichment>;
  savedEnrichmentCache: Record<string, PlaceEnrichment>;
  mapVisible: boolean;
  style: MapsConfig["style"] | undefined;
  place: PinnedLocation | undefined;
  activePoiVisual: PoiVisual | undefined;
  selectedSavedPlace: SavedPlace | undefined;
  days: TripDaySlot[];
  selectedDay: string;
  defaultDay: string;
  placeStatus: string;
  lookingUpAddress: boolean;
  bookingsByStopId: Map<string, TripBooking[]>;
  exploreResults: PinnedLocation[];
  mapDays: TripDaySlot[];
  continuationsByDate: ReturnType<typeof buildDayContinuations>;
  snapshot: TripSnapshot;
  inbound: ReadonlyMap<string, TravelLeg>;
  directionsProvider: ReturnType<typeof useTheme>["directionsProvider"];
}

export function usePlanInspectorData({
  selectedStop,
  pins,
  savedPlaces,
  stopEnrichmentCache,
  savedEnrichmentCache,
  mapVisible,
  style,
  place,
  activePoiVisual,
  selectedSavedPlace,
  days,
  selectedDay,
  defaultDay,
  placeStatus,
  lookingUpAddress,
  bookingsByStopId,
  exploreResults,
  mapDays,
  continuationsByDate,
  snapshot,
  inbound,
  directionsProvider,
}: UsePlanInspectorDataProps) {
  const selectedStopPin = useMemo(
    () =>
      selectedStop
        ? pins.find(
            (pin) =>
              pin.id === selectedStop.id ||
              pin.id === `${selectedStop.id}:arrival` ||
              pin.occurrences?.some((occ) => occ.stopId === selectedStop.id),
          )
        : undefined,
    [selectedStop, pins],
  );
  const selectedStopSavedMatch = useMemo(
    () =>
      selectedStop
        ? findMatchingSavedPlaceForStop(selectedStop, savedPlaces)
        : undefined,
    [selectedStop, savedPlaces],
  );
  const selectedStopEnrichment = selectedStop
    ? (selectedStop.location?.metadata?.enrichment ??
      stopEnrichmentCache[selectedStop.id] ??
      selectedStopSavedMatch?.location.metadata?.enrichment ??
      (selectedStopSavedMatch
        ? savedEnrichmentCache[selectedStopSavedMatch.id]
        : undefined))
    : undefined;
  const selectedStopSchedule = selectedStop
    ? formatStopSchedule(
        selectedStop.dayDate,
        selectedStop.start,
        selectedStop.end,
      )
    : null;

  const mapCredits =
    mapVisible && (style?.mode === "custom" || style?.mode === "openfreemap");
  const inspectorCredits = (
    place ?? selectedStop?.location
  )?.metadata?.attribution?.filter(
    (credit) => !mapCredits || !style?.attribution?.includes(credit),
  );
  const placeCategoryLabel = place?.metadata?.category;
  const placeCategoryGroup = activePoiVisual?.group;
  const showPlaceCategoryGroup = Boolean(
    placeCategoryGroup &&
      (!placeCategoryLabel ||
        placeCategoryGroup.toLowerCase() !== placeCategoryLabel.toLowerCase()),
  );
  const hasPlaceCategoryMeta = Boolean(
    showPlaceCategoryGroup || placeCategoryLabel,
  );
  const selectedPlacePlannedMatches = useMemo(
    () =>
      selectedSavedPlace
        ? findPlannedMatchesForPlace(selectedSavedPlace, days)
        : [],
    [selectedSavedPlace, days],
  );
  const selectedPlacePlannedBadge = formatPlannedDayBadge(
    selectedPlacePlannedMatches,
  );
  const activeTargetDay = selectedDay !== "all" ? selectedDay : defaultDay;
  const hasMultipleDays = days.length > 1;
  const showVisiblePlaceStatus = Boolean(placeStatus && !lookingUpAddress);
  const hasPlaceExtra = Boolean(
    place?.metadata?.timeZone ||
      (inspectorCredits && inspectorCredits.length > 0) ||
      showVisiblePlaceStatus,
  );
  const stopScheduleText = selectedStopSchedule
    ? [selectedStopSchedule.startText, selectedStopSchedule.endText]
        .filter(Boolean)
        .join(" - ")
    : "";
  const stopLocationSub =
    selectedStop?.location?.address ||
    (selectedStop?.location?.name &&
    selectedStop.location.name !== selectedStop.title
      ? selectedStop.location.name
      : undefined);
  const selectedStopBookings = selectedStop
    ? (bookingsByStopId.get(selectedStop.id) ?? [])
    : [];
  const selectedStopBookingId =
    selectedStopBookings[0]?.id ?? selectedStop?.bookings[0]?.id;
  const detourMeters =
    place &&
    exploreResults.some(
      (result) =>
        result === place ||
        (result.latitude === place.latitude &&
          result.longitude === place.longitude),
    )
      ? Math.min(
          ...mapDays.flatMap((slot) =>
            slot.stops.flatMap((stop) => {
              const point = coordinates(stop.location);
              return point
                ? [
                    nearbyDistanceMeters(point, [
                      place.longitude,
                      place.latitude,
                    ]),
                  ]
                : [];
            }),
          ),
        )
      : Infinity;
  const selectedStopDirections = useMemo(() => {
    if (!selectedStop) return null;
    const stopDay = days.find((item) => item.date === selectedStop.dayDate);
    const stopIdx = stopDay
      ? stopDay.stops.findIndex((item) => item.id === selectedStop.id)
      : -1;
    const arrivalStops = (continuationsByDate.get(selectedStop.dayDate) ?? [])
      .filter((item) => item.kind === "arrival")
      .map((item) => item.stop);
    const preceding =
      stopDay && stopIdx >= 0
        ? resolvePrecedingOriginForStop(
            stopDay.date,
            stopDay.stops,
            stopIdx,
            arrivalStops,
            resolveDayOrigin(snapshot, stopDay.date),
          )
        : { origin: null };
    const inboundLeg = inbound.get(selectedStop.id);
    const plannedMode: RouteMode =
      inboundLeg &&
      inboundLeg.toStopId === selectedStop.id &&
      (inboundLeg.mode === "walking" ||
        inboundLeg.mode === "cycling" ||
        inboundLeg.mode === "driving")
        ? inboundLeg.mode
        : "walking";
    return buildDirectionsHandoff(
      selectedStop.location ?? selectedStop.arrivalLocation,
      preceding.origin,
      plannedMode,
      directionsProvider,
    );
  }, [
    selectedStop,
    days,
    continuationsByDate,
    inbound,
    snapshot,
    directionsProvider,
  ]);
  const selectedPlaceDirections = place
    ? buildDirectionsHandoff(place, undefined, "walking", directionsProvider)
    : null;

  return {
    selectedStopPin,
    selectedStopSavedMatch,
    selectedStopEnrichment,
    mapCredits,
    inspectorCredits,
    placeCategoryLabel,
    placeCategoryGroup,
    showPlaceCategoryGroup,
    hasPlaceCategoryMeta,
    selectedPlacePlannedMatches,
    selectedPlacePlannedBadge,
    activeTargetDay,
    hasMultipleDays,
    showVisiblePlaceStatus,
    hasPlaceExtra,
    stopScheduleText,
    stopLocationSub,
    selectedStopBookingId,
    detourMeters,
    selectedStopDirections,
    selectedPlaceDirections,
  };
}
