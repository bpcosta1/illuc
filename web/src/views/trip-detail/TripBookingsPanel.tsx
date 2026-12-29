import type { Dispatch,RefObject,SetStateAction } from "react";
import type { ApiClient } from "../../api/client";
import type {
AddTripChoice,
ItineraryStop,
TripSnapshot,
} from "../../api/types";
import type { BookingsFilter } from "../../components/trip/bookingsModel";
import { TripBookingsTab } from "../../components/trip/TripBookingsTab";
import type { TripDaySlot } from "../../lib/dates";
import { coordinates } from "../../lib/maps";
import type { TripDestination } from "../../lib/tripWorkspaceNav";
import type {
FetchTripSnapshot,
StayEditorState,
StopEditorState,
StopSelection,
TransportEditorState,
} from "./types";

interface TripBookingsPanelProps {
  workspaceTab: TripDestination;
  bookingsScrollRef: RefObject<HTMLDivElement | null>;
  panelScrollRef: RefObject<{ plan: number; saved: number; bookings: number }>;
  api: ApiClient;
  snapshot: TripSnapshot;
  applySnapshot: (next: TripSnapshot) => void;
  online: boolean;
  daySlots: TripDaySlot[];
  canEdit: boolean;
  selectedBookingId: string | undefined;
  bookingStopId: string | undefined;
  handleAddChoice: (
    dayDate: string,
    choice: AddTripChoice,
    source?: "itinerary" | "bookings",
  ) => void;
  setStayEditor: Dispatch<SetStateAction<StayEditorState | null>>;
  setTransportEditor: Dispatch<SetStateAction<TransportEditorState | null>>;
  bookingsFilter: BookingsFilter;
  setBookingsFilter: Dispatch<SetStateAction<BookingsFilter>>;
  updateBookingSelection: (bookingId?: string, stopId?: string) => void;
  setStopEditor: Dispatch<SetStateAction<StopEditorState | null>>;
  showOnMap: (stop: ItineraryStop) => void;
  setSelectedDay: Dispatch<SetStateAction<string | undefined>>;
  setSelection: Dispatch<SetStateAction<StopSelection | undefined>>;
  focusStopInDom: (stop: ItineraryStop, hideMap: boolean) => void;
  fetchSnapshot: FetchTripSnapshot;
}

export function TripBookingsPanel({
  workspaceTab,
  bookingsScrollRef,
  panelScrollRef,
  api,
  snapshot,
  applySnapshot,
  online,
  daySlots,
  canEdit,
  selectedBookingId,
  bookingStopId,
  handleAddChoice,
  setStayEditor,
  setTransportEditor,
  bookingsFilter,
  setBookingsFilter,
  updateBookingSelection,
  setStopEditor,
  showOnMap,
  setSelectedDay,
  setSelection,
  focusStopInDom,
  fetchSnapshot,
}: TripBookingsPanelProps) {
  return (
    <>
      {workspaceTab === "bookings" && (
        <div className="relative flex-1 min-h-0 w-full overflow-hidden bg-surface-subtle">
          <div className="absolute inset-0 flex flex-col overflow-hidden bg-surface min-[960px]:inset-x-[var(--plan-gutter)] min-[960px]:top-[var(--plan-content-top)] min-[960px]:bottom-[var(--plan-gutter)] min-[960px]:rounded-[var(--plan-panel-radius)] min-[960px]:border min-[960px]:border-solid min-[960px]:border-divider min-[960px]:shadow-card">
            <div
              ref={bookingsScrollRef}
              className="flex-1 min-h-0 overflow-y-auto overflow-x-hidden overscroll-y-contain min-[960px]:px-6 min-[960px]:py-2 [scrollbar-width:thin]"
              onScroll={(event) => {
                panelScrollRef.current.bookings = event.currentTarget.scrollTop;
              }}
            >
              <TripBookingsTab
                api={api}
                snapshot={snapshot}
                onSnapshot={applySnapshot}
                online={online}
                daySlots={daySlots}
                canEdit={canEdit}
                selectedBookingId={selectedBookingId}
                selectedStopId={bookingStopId}
                onAddStay={(dayDate) =>
                  handleAddChoice(dayDate, "stay", "bookings")
                }
                onEditStay={(stay) => setStayEditor({ mode: "edit", stay })}
                onAddTransport={(dayDate) =>
                  handleAddChoice(dayDate, "transport", "bookings")
                }
                onEditTransport={(transport) =>
                  setTransportEditor({ mode: "edit", transport })
                }
                filter={bookingsFilter}
                onFilterChange={setBookingsFilter}
                onSelectBooking={updateBookingSelection}
                onEditStop={(stop) => setStopEditor({ mode: "edit", stop })}
                onShowOnMap={showOnMap}
                onViewStop={(stop) => {
                  setSelectedDay(stop.dayDate);
                  const point =
                    coordinates(stop.location) ??
                    coordinates(stop.arrivalLocation);
                  if (point) setSelection({ stopId: stop.id, point });
                  focusStopInDom(stop, false);
                }}
                onReloadLatest={() => fetchSnapshot({ force: true })}
              />
            </div>
          </div>
        </div>
      )}
    </>
  );
}
