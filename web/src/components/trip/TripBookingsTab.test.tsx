import { useState } from "react";
import { fireEvent, render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { describe, expect, it, vi } from "vitest";
import { ApiError, type ApiClient } from "../../api/client";
import type {
  ItineraryStop,
  Ticket,
  TripBooking,
  TripMember,
  TripSnapshot,
  WriteBookingRequest,
  WriteTicketRequest,
} from "../../api/types";
import type { TripDaySlot } from "../../lib/dates";
import { TripBookingsTab, type TripBookingsTabProps } from "./TripBookingsTab";

const ANA_ID = "00000000-0000-4000-8000-000000000001";
const JOAO_ID = "00000000-0000-4000-8000-000000000002";
const SOFIA_ID = "00000000-0000-4000-8000-000000000003";

const MEMBERS: TripMember[] = [
  {
    user: { id: ANA_ID, username: "ana", displayName: "Ana Costa" },
    role: "owner",
    joinedAt: "2027-01-01T10:00:00Z",
  },
  {
    user: { id: JOAO_ID, username: "joao", displayName: "João Silva" },
    role: "editor",
    joinedAt: "2027-01-02T10:00:00Z",
  },
  {
    user: { id: SOFIA_ID, username: "sofia", displayName: "Sofia Viewer" },
    role: "viewer",
    joinedAt: "2027-01-03T10:00:00Z",
  },
];

function makeStops(): ItineraryStop[] {
  return [
    {
      id: "stop-tour",
      tripId: "trip-porto",
      dayDate: "2027-05-15",
      position: 0,
      category: "activity",
      title: "Palácio da Bolsa",
      start: { date: "2027-05-15", time: "12:30", timeZone: "Europe/Lisbon" },
      location: {
        name: "Palácio da Bolsa",
        address: "Rua de Ferreira Borges, Porto",
        latitude: 41.1414,
        longitude: -8.6156,
      },
      bookings: [],
      createdAt: "2027-01-01T10:00:00Z",
      updatedAt: "2027-01-01T10:00:00Z",
    },
    {
      id: "stop-out-flight",
      tripId: "trip-porto",
      dayDate: "2027-05-14",
      position: 0,
      category: "flight",
      title: "Paris to Porto",
      start: { date: "2027-05-14", time: "09:15", timeZone: "Europe/Paris" },
      location: { name: "ORY", latitude: 48.7262, longitude: 2.3652 },
      arrivalLocation: { name: "OPO", latitude: 41.2481, longitude: -8.6814 },
      bookings: [],
      createdAt: "2027-01-01T10:00:00Z",
      updatedAt: "2027-01-01T10:00:00Z",
    },
    {
      id: "stop-return-flight",
      tripId: "trip-porto",
      dayDate: "2027-05-18",
      position: 0,
      category: "flight",
      title: "Lisbon to Paris",
      start: { date: "2027-05-18", time: "18:25", timeZone: "Europe/Lisbon" },
      location: { name: "LIS", latitude: 38.7756, longitude: -9.1354 },
      arrivalLocation: { name: "ORY", latitude: 48.7262, longitude: 2.3652 },
      bookings: [],
      createdAt: "2027-01-01T10:00:00Z",
      updatedAt: "2027-01-01T10:00:00Z",
    },
  ];
}

function makeDaySlots(stops: ItineraryStop[]): TripDaySlot[] {
  const byDate = new Map<string, ItineraryStop[]>();
  for (const stop of stops) {
    const list = byDate.get(stop.dayDate) ?? [];
    list.push(stop);
    byDate.set(stop.dayDate, list);
  }
  return [
    { date: "2027-05-14", stops: byDate.get("2027-05-14") ?? [], dayNumber: 1, isOutsideTripRange: false },
    { date: "2027-05-15", stops: byDate.get("2027-05-15") ?? [], dayNumber: 2, isOutsideTripRange: false },
    { date: "2027-05-18", stops: byDate.get("2027-05-18") ?? [], dayNumber: 5, isOutsideTripRange: false },
  ];
}

function makeBaseSnapshot(options?: {
  bookings?: TripBooking[];
  stops?: ItineraryStop[];
  role?: "owner" | "editor" | "viewer";
  revision?: number;
}): TripSnapshot {
  const stops = options?.stops ?? makeStops();
  return {
    trip: {
      id: "trip-porto",
      title: "Porto",
      homeTimeZone: "Europe/Lisbon",
      startDate: "2027-05-14",
      endDate: "2027-05-18",
      revision: options?.revision ?? 4,
      createdAt: "2027-01-01T10:00:00Z",
      updatedAt: "2027-01-01T10:00:00Z",
      role: options?.role ?? "owner",
      memberCount: MEMBERS.length,
      owner: MEMBERS[0]!.user,
    },
    days: [
      { date: "2027-05-14", stops: stops.filter((s) => s.dayDate === "2027-05-14") },
      { date: "2027-05-15", stops: stops.filter((s) => s.dayDate === "2027-05-15") },
      { date: "2027-05-18", stops: stops.filter((s) => s.dayDate === "2027-05-18") },
    ],
    ...(options?.bookings !== undefined ? { bookings: options.bookings } : {}),
    snapshotVersion: 1,
    generatedAt: "2027-01-01T10:00:00Z",
  };
}

interface HarnessOptions {
  initialSnapshot?: TripSnapshot;
  initialTickets?: Ticket[];
  currentUserId?: string;
  online?: boolean;
  canEdit?: boolean;
  selectedBookingId?: string;
  apiOverrides?: Partial<ApiClient>;
  onEditStop?: (stop: ItineraryStop) => void;
  onShowOnMap?: (stop: ItineraryStop) => void;
  onViewStop?: (stop: ItineraryStop) => void;
  onAddTransport?: (date: string) => void;
}

function renderHarness(options: HarnessOptions = {}) {
  let seq = 10;
  const nextId = (prefix: string) => `${prefix}-${++seq}`;

  const defaultBookings: TripBooking[] = [
    {
      id: "bk-bolsa",
      title: "Palácio da Bolsa",
      category: "activity",
      stopIds: ["stop-tour"],
      provider: "Guided tour",
      referenceCode: "PB-58291",
      url: "https://palaciodabolsa.example/pb-58291",
      notes: "Arrive 15 min before tour.",
      start: { date: "2027-05-15", time: "12:30", timeZone: "Europe/Lisbon" },
    },
    {
      id: "bk-hotel",
      title: "Porto River",
      category: "stay",
      stopIds: [],
      provider: "Ribeira · 1 room",
      referenceCode: "HTL-2027",
      start: { date: "2027-05-14", time: "15:00", timeZone: "Europe/Lisbon" },
      end: { date: "2027-05-18", time: "11:00", timeZone: "Europe/Lisbon" },
    },
    {
      id: "bk-flight",
      title: "Lisbon to Paris",
      category: "transport",
      stopIds: ["stop-return-flight"],
      provider: "TP 438",
      referenceCode: "TP438X",
      start: { date: "2027-05-18", time: "18:25", timeZone: "Europe/Lisbon" },
    },
    {
      id: "bk-past",
      title: "Airport Shuttle",
      category: "transport",
      stopIds: [],
      provider: "AeroBus",
      referenceCode: "BUS-001",
      start: { date: "2025-05-10", time: "07:00", timeZone: "Europe/Lisbon" },
    },
  ];

  const defaultTickets: Ticket[] = [
    {
      id: "tk-ana",
      bookingId: "bk-bolsa",
      uploaderId: ANA_ID,
      label: "Admission",
      holderIds: [ANA_ID],
      recipientIds: [ANA_ID],
      mediaType: "application/pdf",
      sizeBytes: 245_760,
    },
    {
      id: "tk-joao",
      bookingId: "bk-bolsa",
      uploaderId: ANA_ID,
      label: "Admission",
      holderIds: [JOAO_ID],
      recipientIds: [JOAO_ID],
      mediaType: "application/pdf",
      sizeBytes: 210_000,
    },
  ];

  let serverSnapshot =
    options.initialSnapshot ?? makeBaseSnapshot({ bookings: defaultBookings });
  let serverTickets = [...(options.initialTickets ?? defaultTickets)];
  const currentUserId = options.currentUserId ?? ANA_ID;

  const createBookingMock = vi.fn(async (_tripId: string, payload: WriteBookingRequest) => {
    if (payload.expectedRevision !== serverSnapshot.trip.revision) {
      throw new ApiError({
        kind: "conflict",
        status: 409,
        code: "stale_revision",
        message: "Trip revision mismatch",
        expectedRevision: payload.expectedRevision,
        currentRevision: serverSnapshot.trip.revision,
      });
    }
    const created: TripBooking = {
      id: nextId("bk"),
      title: payload.title,
      category: payload.category,
      stopIds: [...payload.stopIds],
      provider: payload.provider ?? null,
      referenceCode: payload.referenceCode ?? null,
      url: payload.url ?? null,
      notes: payload.notes ?? null,
      start: payload.start,
      end: payload.end,
    };
    serverSnapshot = {
      ...serverSnapshot,
      trip: { ...serverSnapshot.trip, revision: serverSnapshot.trip.revision + 1 },
      bookings: [...(serverSnapshot.bookings ?? []), created],
    };
    return serverSnapshot;
  });

  const updateBookingMock = vi.fn(
    async (_tripId: string, bookingId: string, payload: WriteBookingRequest) => {
      if (payload.expectedRevision !== serverSnapshot.trip.revision) {
        throw new ApiError({
          kind: "conflict",
          status: 409,
          code: "stale_revision",
          message: "Trip revision mismatch",
          expectedRevision: payload.expectedRevision,
          currentRevision: serverSnapshot.trip.revision,
        });
      }
      serverSnapshot = {
        ...serverSnapshot,
        trip: { ...serverSnapshot.trip, revision: serverSnapshot.trip.revision + 1 },
        bookings: (serverSnapshot.bookings ?? []).map((item) =>
          item.id === bookingId
            ? {
                id: bookingId,
                title: payload.title,
                category: payload.category,
                stopIds: [...payload.stopIds],
                provider: payload.provider ?? null,
                referenceCode: payload.referenceCode ?? null,
                url: payload.url ?? null,
                notes: payload.notes ?? null,
                start: payload.start,
                end: payload.end,
              }
            : item,
        ),
      };
      return serverSnapshot;
    },
  );

  const deleteBookingMock = vi.fn(
    async (_tripId: string, bookingId: string, expectedRevision: number) => {
      if (expectedRevision !== serverSnapshot.trip.revision) {
        throw new ApiError({
          kind: "conflict",
          status: 409,
          code: "stale_revision",
          message: "Trip revision mismatch",
        });
      }
      if (serverTickets.some((t) => t.bookingId === bookingId)) {
        throw new ApiError({
          kind: "conflict",
          status: 409,
          code: "booking_has_tickets",
          message: "Delete all tickets on this booking before removing the booking.",
        });
      }
      serverSnapshot = {
        ...serverSnapshot,
        trip: { ...serverSnapshot.trip, revision: serverSnapshot.trip.revision + 1 },
        bookings: (serverSnapshot.bookings ?? []).filter((item) => item.id !== bookingId),
      };
      return serverSnapshot;
    },
  );

  const listTicketsMock = vi.fn(async () => ({
    tickets: serverTickets.filter(
      (ticket) =>
        ticket.uploaderId === currentUserId || ticket.recipientIds.includes(currentUserId),
    ),
  }));

  const createTicketMock = vi.fn(
    async (_tripId: string, bookingId: string | null, payload: WriteTicketRequest) => {
      if (payload.expectedRevision !== serverSnapshot.trip.revision) {
        throw new ApiError({
          kind: "conflict",
          status: 409,
          code: "stale_revision",
          message: "Trip revision mismatch",
        });
      }
      const booking = payload.newBooking;
      const resolvedBookingId = bookingId ?? nextId("bk");
      const bookings = serverSnapshot.bookings ?? [];
      const nextBookings = booking
        ? [...bookings, { ...booking, id: resolvedBookingId }]
        : bookings;
      const created: Ticket = {
        id: nextId("tk"),
        bookingId: resolvedBookingId,
        uploaderId: currentUserId,
        label: payload.label,
        holderIds: [...payload.holderIds],
        recipientIds: [...payload.recipientIds],
        ...(payload.url ? { url: payload.url } : {}),
        ...(payload.mediaType ? { mediaType: payload.mediaType } : {}),
        ...(payload.contentBase64
          ? { sizeBytes: Math.floor((payload.contentBase64.length * 3) / 4) }
          : {}),
      };
      serverTickets = [...serverTickets, created];
      serverSnapshot = {
        ...serverSnapshot,
        bookings: nextBookings,
        trip: { ...serverSnapshot.trip, revision: serverSnapshot.trip.revision + 1 },
      };
      return serverSnapshot;
    },
  );

  const updateTicketMock = vi.fn(
    async (_tripId: string, ticketId: string, payload: WriteTicketRequest) => {
      const existing = serverTickets.find((t) => t.id === ticketId);
      if (!existing) {
        throw new ApiError({ kind: "not_found", status: 404, code: "not_found", message: "Missing" });
      }
      if (payload.expectedRevision !== serverSnapshot.trip.revision) {
        throw new ApiError({
          kind: "conflict",
          status: 409,
          code: "stale_revision",
          message: "Trip revision mismatch",
        });
      }
      const replaced: Ticket = {
        id: nextId("tk-replaced"),
        bookingId: existing.bookingId,
        uploaderId: existing.uploaderId,
        label: payload.label,
        holderIds: [...payload.holderIds],
        recipientIds: [...payload.recipientIds],
        ...(payload.url
          ? { url: payload.url }
          : payload.mediaType
            ? {
                mediaType: payload.mediaType,
                sizeBytes: payload.contentBase64
                  ? Math.floor((payload.contentBase64.length * 3) / 4)
                  : existing.sizeBytes,
              }
            : {
                url: existing.url,
                mediaType: existing.mediaType,
                sizeBytes: existing.sizeBytes,
              }),
      };
      serverTickets = serverTickets.map((t) => (t.id === ticketId ? replaced : t));
      serverSnapshot = {
        ...serverSnapshot,
        trip: { ...serverSnapshot.trip, revision: serverSnapshot.trip.revision + 1 },
      };
      return serverSnapshot;
    },
  );

  const deleteTicketMock = vi.fn(
    async (_tripId: string, ticketId: string, expectedRevision: number) => {
      if (expectedRevision !== serverSnapshot.trip.revision) {
        throw new ApiError({
          kind: "conflict",
          status: 409,
          code: "stale_revision",
          message: "Trip revision mismatch",
        });
      }
      serverTickets = serverTickets.filter((t) => t.id !== ticketId);
      serverSnapshot = {
        ...serverSnapshot,
        trip: { ...serverSnapshot.trip, revision: serverSnapshot.trip.revision + 1 },
      };
      return serverSnapshot;
    },
  );

  const archiveUnavailableTicketsMock = vi.fn(
    async (_tripId: string, _bookingId: string, expectedRevision: number) => {
      if (expectedRevision !== serverSnapshot.trip.revision) {
        throw new ApiError({
          kind: "conflict",
          status: 409,
          code: "stale_revision",
          message: "Trip revision mismatch",
        });
      }
      serverSnapshot = {
        ...serverSnapshot,
        trip: { ...serverSnapshot.trip, revision: serverSnapshot.trip.revision + 1 },
      };
      return serverSnapshot;
    },
  );

  const getTicketFileMock = vi.fn(async (_tripId: string, ticketId: string) => {
    const ticket = serverTickets.find((t) => t.id === ticketId);
    const type = ticket?.mediaType ?? "application/pdf";
    return new Blob(["%PDF-1.4 ticket-bytes"], { type });
  });

  const listTripMembersMock = vi.fn(async () => ({
    tripId: serverSnapshot.trip.id,
    myRole: serverSnapshot.trip.role ?? "owner",
    members: MEMBERS,
    pendingInvitations: [],
  }));

  const getTripSnapshotMock = vi.fn(async () => ({
    notModified: false,
    snapshot: serverSnapshot,
    etag: `"rev-${serverSnapshot.trip.revision}"`,
  }));

  const api = {
    createBooking: createBookingMock,
    updateBooking: updateBookingMock,
    deleteBooking: deleteBookingMock,
    listTickets: listTicketsMock,
    createTicket: createTicketMock,
    updateTicket: updateTicketMock,
    deleteTicket: deleteTicketMock,
    archiveUnavailableTickets: archiveUnavailableTicketsMock,
    getTicketFile: getTicketFileMock,
    listTripMembers: listTripMembersMock,
    getTripSnapshot: getTripSnapshotMock,
    ...options.apiOverrides,
  } as unknown as ApiClient;

  const onEditStop = options.onEditStop ?? vi.fn();
  const onShowOnMap = options.onShowOnMap ?? vi.fn();
  const onViewStop = options.onViewStop ?? vi.fn();
  const onAddTransport = options.onAddTransport ?? vi.fn();

  const stops = serverSnapshot.days.flatMap((d) => d.stops);
  const daySlots = makeDaySlots(stops);

  function StatefulWrapper(props: {
    online?: boolean;
    selectedBookingId?: string;
    canEdit?: boolean;
  }) {
    const [snap, setSnap] = useState<TripSnapshot>(serverSnapshot);
    return (
      <TripBookingsTab
        daySlots={daySlots}
        canEdit={props.canEdit}
        onEditStop={onEditStop}
        onShowOnMap={onShowOnMap}
        onViewStop={onViewStop}
        onAddTransport={onAddTransport}
        api={api}
        snapshot={snap}
        onSnapshot={setSnap}
        online={props.online ?? true}
        selectedBookingId={props.selectedBookingId}
        currentUserId={currentUserId}
      />
    );
  }

  const rendered = render(
    <StatefulWrapper
      online={options.online}
      selectedBookingId={options.selectedBookingId}
      canEdit={options.canEdit}
    />,
  );

  return {
    ...rendered,
    api,
    mocks: {
      createBooking: createBookingMock,
      updateBooking: updateBookingMock,
      deleteBooking: deleteBookingMock,
      listTickets: listTicketsMock,
      createTicket: createTicketMock,
      updateTicket: updateTicketMock,
      deleteTicket: deleteTicketMock,
      archiveUnavailableTickets: archiveUnavailableTicketsMock,
      getTicketFile: getTicketFileMock,
      listTripMembers: listTripMembersMock,
      getTripSnapshot: getTripSnapshotMock,
      onEditStop,
      onShowOnMap,
      onViewStop,
      onAddTransport,
    },
    bumpServerRevision: () => {
      serverSnapshot = {
        ...serverSnapshot,
        trip: { ...serverSnapshot.trip, revision: serverSnapshot.trip.revision + 1 },
      };
    },
    rerenderWith: (next: Partial<Pick<TripBookingsTabProps, "online" | "selectedBookingId" | "canEdit">>) =>
      rendered.rerender(
        <StatefulWrapper
          online={next.online ?? options.online}
          selectedBookingId={next.selectedBookingId ?? options.selectedBookingId}
          canEdit={next.canEdit ?? options.canEdit}
        />,
      ),
  };
}

describe("TripBookingsTab", () => {
  it("renders single chronological bookings list, inline Next pass once, drawer details, filters, collapsible Past, and Copy", async () => {
    const user = userEvent.setup();
    const writeText = vi.fn().mockResolvedValue(undefined);
    Object.defineProperty(navigator, "clipboard", {
      configurable: true,
      value: { writeText },
    });

    const { mocks } = renderHarness();

    // Loads private passes and displays Next pass inline ONCE inside the matching row (no duplicate heading or hero card).
    const inlinePasses = await screen.findAllByRole("region", { name: "Next pass" });
    expect(inlinePasses).toHaveLength(1);
    expect(screen.queryByRole("heading", { level: 2, name: /^(Tickets|Bookings)$/i })).not.toBeInTheDocument();
    expect(screen.queryByRole("dialog", { name: /Booking details/i })).not.toBeInTheDocument();

    // Past section is collapsed by default without permanent count noise.
    const pastSummary = screen.getByText("Past");
    expect(pastSummary.closest("details")).not.toHaveAttribute("open");

    // Select Palácio da Bolsa to open details in a drawer.
    const bolsaRowBtn = screen.getByRole("button", { name: /Palácio da Bolsa/i });
    await user.click(bolsaRowBtn);
    const detailDrawer = screen.getByRole("dialog", {
      name: /Booking details for Palácio da Bolsa/i,
    });
    expect(within(detailDrawer).getByText("PB-58291")).toBeInTheDocument();
    expect(within(detailDrawer).getByText("Ana Costa")).toBeInTheDocument();
    expect(within(detailDrawer).getByText("João Silva")).toBeInTheDocument();

    // Copy booking reference works.
    await user.click(
      within(detailDrawer).getByRole("button", { name: "Copy booking reference PB-58291" }),
    );
    expect(writeText).toHaveBeenCalledWith("PB-58291");
    await within(detailDrawer).findByText("Copied");

    // View in plan invokes callback for linked stop and closes drawer.
    await user.click(within(detailDrawer).getByRole("button", { name: /View in plan/i }));
    expect(mocks.onViewStop).toHaveBeenCalledWith(expect.objectContaining({ id: "stop-tour" }));
    expect(screen.queryByRole("dialog", { name: /Booking details/i })).not.toBeInTheDocument();

    // Re-open drawer and verify Escape closes it and restores focus to trigger.
    await user.click(bolsaRowBtn);
    await screen.findByRole("dialog", { name: /Booking details for Palácio da Bolsa/i });
    await user.keyboard("{Escape}");
    expect(screen.queryByRole("dialog", { name: /Booking details/i })).not.toBeInTheDocument();
    expect(bolsaRowBtn).toHaveFocus();

    // Simplified filter pills: All and Mine (no redundant category filters or Add transport).
    expect(screen.queryByRole("button", { name: "Transport" })).not.toBeInTheDocument();
    expect(screen.queryByRole("button", { name: "Stays" })).not.toBeInTheDocument();
    expect(screen.getByRole("button", { name: /Add transportation/i })).toBeInTheDocument();

    await user.click(screen.getByRole("button", { name: "Mine" }));
    const mineList = screen.getByRole("region", { name: "Upcoming bookings" });
    expect(within(mineList).getByRole("button", { name: /Palácio da Bolsa/i })).toBeInTheDocument();
    expect(within(mineList).queryByRole("button", { name: /Porto River/i })).not.toBeInTheDocument();

    await user.click(screen.getByRole("button", { name: "All" }));
    const allList = screen.getByRole("region", { name: "Upcoming bookings" });
    expect(within(allList).getByRole("button", { name: /Porto River/i })).toBeInTheDocument();
  });

  it("creates a multi-stop booking, flags confirmed time discrepancies, and displays Outbound and Return rows", { timeout: 15_000 }, async () => {
    const user = userEvent.setup();
    const { mocks } = renderHarness();
    await screen.findByRole("region", { name: "Next pass" });

    // Create a round-trip flight booking via the unified Add menu linked to TWO stops.
    await user.click(screen.getByRole("button", { name: /^Add$/i }));
    await user.click(screen.getByRole("menuitem", { name: /Reservation/i }));
    const dialog = await screen.findByRole("dialog", { name: /Add booking/i });

    await user.type(within(dialog).getByLabelText(/^Title$/i), "TAP Roundtrip");
    await user.click(within(dialog).getByRole("radio", { name: /^Transportation$/i }));
    await user.type(within(dialog).getByLabelText(/Provider/i), "TAP Air Portugal");
    await user.type(within(dialog).getByLabelText(/Booking reference/i), "TAP-999");

    // Link BOTH outbound and return stops.
    await user.click(within(dialog).getByLabelText(/Paris to Porto/i));
    await user.click(within(dialog).getByLabelText(/Lisbon to Paris/i));

    // Set confirmed start time differing from 09:15 planned on Paris to Porto.
    await user.click(within(dialog).getByLabelText(/Confirmed start time/i));
    const startDate = within(dialog).getByLabelText(/Start date/i);
    await user.clear(startDate);
    await user.type(startDate, "2027-05-14");
    const startTime = within(dialog).getByLabelText(/^Start time$/i);
    await user.clear(startTime);
    await user.type(startTime, "08:00");

    await user.click(within(dialog).getByRole("button", { name: /Save booking/i }));

    await waitFor(() => expect(mocks.createBooking).toHaveBeenCalledTimes(1));
    expect(mocks.createBooking).toHaveBeenCalledWith(
      "trip-porto",
      expect.objectContaining({
        expectedRevision: 4,
        title: "TAP Roundtrip",
        category: "transport",
        stopIds: ["stop-out-flight", "stop-return-flight"],
        provider: "TAP Air Portugal",
        referenceCode: "TAP-999",
      }),
    );

    // Detail drawer selects the newly created booking, shows both linked events AND time discrepancy.
    const detail = await screen.findByRole("dialog", {
      name: /Booking details for TAP Roundtrip/i,
    });
    expect(within(detail).getByText(/Confirmed time differs from plan/i)).toBeInTheDocument();
    expect(within(detail).getByText(/Linked events under this confirmation \(2\)/i)).toBeInTheDocument();

    // Closing drawer reveals separate Outbound and Return rows in the chronological timeline.
    await user.click(within(detail).getByRole("button", { name: "Close booking details" }));
    const upcoming = screen.getByRole("region", { name: "Upcoming bookings" });
    expect(within(upcoming).getByText("Outbound")).toBeInTheDocument();
    expect(within(upcoming).getByText("Return")).toBeInTheDocument();
  });

  it("edits and deletes an existing flight booking without tickets", async () => {
    const user = userEvent.setup();
    const { mocks } = renderHarness({ selectedBookingId: "bk-flight" });
    await screen.findByRole("region", { name: "Next pass" });
    const detail = await screen.findByRole("dialog", {
      name: /Booking details for Lisbon to Paris/i,
    });
    await user.click(within(detail).getByRole("button", { name: /More actions for Lisbon to Paris/i }));
    await user.click(within(detail).getByRole("button", { name: /Edit booking/i }));
    const editDialog = await screen.findByRole("dialog", { name: /Edit booking/i });
    const titleInput = within(editDialog).getByLabelText(/^Title$/i);
    await user.clear(titleInput);
    await user.type(titleInput, "TAP Roundtrip Updated");
    await user.click(within(editDialog).getByRole("button", { name: /Save changes/i }));

    await waitFor(() => expect(mocks.updateBooking).toHaveBeenCalledTimes(1));
    await screen.findByRole("dialog", {
      name: /Booking details for TAP Roundtrip Updated/i,
    });

    // Delete booking with NO tickets succeeds.
    const updatedDetail = screen.getByRole("dialog", {
      name: /Booking details for TAP Roundtrip Updated/i,
    });
    await user.click(
      within(updatedDetail).getByRole("button", {
        name: /More actions for TAP Roundtrip Updated/i,
      }),
    );
    await user.click(within(updatedDetail).getByRole("button", { name: /Delete booking/i }));
    const confirmDelete = await screen.findByRole("dialog", { name: /Delete "TAP Roundtrip Updated"\?/i });
    await user.click(within(confirmDelete).getByRole("button", { name: /Delete booking/i }));
    await waitFor(() => expect(mocks.deleteBooking).toHaveBeenCalledTimes(1));
  });

  it("blocks deletion of a booking with attached tickets", async () => {
    const user = userEvent.setup();
    const { mocks } = renderHarness();
    await screen.findByRole("region", { name: "Next pass" });
    await user.click(screen.getByRole("button", { name: /Palácio da Bolsa/i }));
    const bolsaDetail = screen.getByRole("dialog", {
      name: /Booking details for Palácio da Bolsa/i,
    });
    await user.click(
      within(bolsaDetail).getByRole("button", { name: /More actions for Palácio da Bolsa/i }),
    );
    await user.click(within(bolsaDetail).getByRole("button", { name: /Delete booking/i }));
    const blockedDialog = await screen.findByRole("dialog", { name: /Delete "Palácio da Bolsa"\?/i });
    await user.click(within(blockedDialog).getByRole("button", { name: /Delete booking/i }));
    expect(
      within(blockedDialog).getByText(/Remove all 2 attached tickets before deleting this booking/i),
    ).toBeInTheDocument();
    expect(mocks.deleteBooking).not.toHaveBeenCalled();
  });

  it("enforces safe sharing defaults, separate holders vs recipients, group PDF warning, file validation, and inline booking+ticket creation", async () => {
    const user = userEvent.setup();
    const { mocks } = renderHarness();
    await screen.findByRole("region", { name: "Next pass" });

    // Open unified Add -> File or link to create a new booking AND upload a PDF in one flow.
    await user.click(screen.getByRole("button", { name: /^Add$/i }));
    await user.click(screen.getByRole("menuitem", { name: /File or link/i }));
    const dialog = await screen.findByRole("dialog", { name: /Add ticket/i });

    await user.selectOptions(within(dialog).getByLabelText(/^Booking$/i), "__new_booking__");
    await user.type(within(dialog).getByLabelText(/Booking title/i), "Serralves Museum");
    await user.type(within(dialog).getByLabelText(/Ticket label/i), "Group Entry");

    // Associate the ticket directly with an itinerary stop from the ticket upload modal!
    const stopsGroup = within(dialog).getByRole("group", { name: "Associated itinerary stops" });
    await user.click(within(stopsGroup).getByLabelText(/Palácio da Bolsa/i));

    // Reject unsupported file types immediately.
    const fileInput = within(dialog).getByLabelText(/Choose original file/i);
    const badHtml = new File(["<html>bad</html>"], "bad.html", { type: "text/html" });
    fireEvent.change(fileInput, { target: { files: [badHtml] } });
    await within(dialog).findByText(/Only PDF, JPEG, and PNG files are supported/i);

    // Upload valid PDF.
    const validPdf = new File(["%PDF-1.7 group-pass"], "group-pass.pdf", {
      type: "application/pdf",
    });
    fireEvent.change(fileInput, { target: { files: [validPdf] } });
    await within(dialog).findByText(/group-pass\.pdf/i);

    // Safe default: before picking holders/recipients, private to uploader only.
    const sharingSummary = within(dialog).getByRole("region", { name: /Sharing summary/i });
    expect(within(sharingSummary).getByText(/Private to you/i)).toBeInTheDocument();

    const holdersGroup = within(dialog).getByRole("group", { name: "Ticket holders" });
    await user.click(within(holdersGroup).getByLabelText(/Ana Costa/i));
    await user.click(within(holdersGroup).getByLabelText(/João Silva/i));

    const recipientsGroup = within(dialog).getByRole("group", { name: "Ticket recipients" });
    expect(within(recipientsGroup).getByLabelText(/João Silva/i)).not.toBeChecked();
    expect(within(sharingSummary).getByText(/Private to you/i)).toBeInTheDocument();
    await user.click(within(recipientsGroup).getByLabelText(/Sofia Viewer/i));

    expect(
      within(sharingSummary).getByText(/This PDF stays as one file\. Everyone with access/i),
    ).toBeInTheDocument();

    expect(within(sharingSummary).getByText(/Sofia Viewer \(viewer\)/i)).toBeInTheDocument();
    expect(within(sharingSummary).queryByText(/João Silva/i)).not.toBeInTheDocument();

    await user.click(within(dialog).getByRole("button", { name: /^Add ticket$/i }));

    await waitFor(() => expect(mocks.createTicket).toHaveBeenCalledTimes(1));
    expect(mocks.createBooking).not.toHaveBeenCalled();
    expect(mocks.createTicket).toHaveBeenCalledWith(
      "trip-porto",
      null,
      expect.objectContaining({
        expectedRevision: 4,
        newBooking: expect.objectContaining({ title: "Serralves Museum", stopIds: ["stop-tour"] }),
        label: "Group Entry",
        holderIds: [ANA_ID, JOAO_ID],
        recipientIds: [SOFIA_ID],
        mediaType: "application/pdf",
        contentBase64: expect.any(String),
      }),
    );
  });

  it("supports issuer link tickets, authenticated file viewing with blob revocation, grant updates without re-upload, and delete", async () => {
    const user = userEvent.setup();
    const createObjectURL = vi.fn(() => "blob:mock-ticket-url");
    const revokeObjectURL = vi.fn();
    vi.stubGlobal("URL", Object.assign(URL, { createObjectURL, revokeObjectURL }));

    const { mocks } = renderHarness({
      initialTickets: [
        {
          id: "tk-png",
          bookingId: "bk-bolsa",
          uploaderId: ANA_ID,
          label: "Gate Barcode",
          holderIds: [ANA_ID],
          recipientIds: [ANA_ID, JOAO_ID],
          mediaType: "image/png",
          sizeBytes: 42_000,
        },
        {
          id: "tk-issuer",
          bookingId: "bk-bolsa",
          uploaderId: ANA_ID,
          label: "Mobile Pass",
          holderIds: [ANA_ID],
          recipientIds: [ANA_ID],
          url: "https://issuer.example/live-pass",
        },
      ],
    });

    await screen.findByRole("region", { name: "Next pass" });
    await user.click(screen.getByRole("button", { name: /Palácio da Bolsa/i }));

    // Issuer link opens safely in new tab.
    const detail = screen.getByRole("dialog", {
      name: /Booking details for Palácio da Bolsa/i,
    });
    const issuerLink = within(detail).getByRole("link", { name: /Open Mobile Pass in issuer app/i });
    expect(issuerLink).toHaveAttribute("href", "https://issuer.example/live-pass");

    // Opening file ticket fetches via authenticated api.getTicketFile and opens zoomable viewer!
    await user.click(within(detail).getByRole("button", { name: /Open Gate Barcode for Ana Costa/i }));
    await waitFor(() => expect(mocks.getTicketFile).toHaveBeenCalledWith("trip-porto", "tk-png"));

    const viewerDialog = await screen.findByRole("dialog", { name: /Gate Barcode/i });
    expect(within(viewerDialog).getByRole("img", { name: /Gate Barcode/i })).toHaveAttribute(
      "src",
      "blob:mock-ticket-url",
    );
    await user.click(within(viewerDialog).getByRole("button", { name: "Zoom in" }));
    expect(within(viewerDialog).getByRole("button", { name: "Reset zoom" })).toHaveTextContent("125%");

    await user.click(within(viewerDialog).getByRole("button", { name: "Done" }));
    expect(revokeObjectURL).toHaveBeenCalledWith("blob:mock-ticket-url");

    // Edit ticket grants while retaining current file (omits mediaType/contentBase64/url).
    await user.click(
      within(detail).getByRole("button", { name: /More actions for ticket Gate Barcode/i }),
    );
    const barcodeActions = within(detail).getByRole("group", {
      name: "Actions for ticket Gate Barcode",
    });
    await user.click(
      within(barcodeActions).getByRole("button", { name: /Edit sharing or replace/i }),
    );

    const editTicketDialog = await screen.findByRole("dialog", { name: "Manage or replace ticket" });
    const recipientsGroup = within(editTicketDialog).getByRole("group", {
      name: "Ticket recipients",
    });
    // Revoking João shows offline recall warning.
    await user.click(within(recipientsGroup).getByLabelText(/João Silva/i));
    expect(
      within(editTicketDialog).getByText(/cannot recall copies already saved offline/i),
    ).toBeInTheDocument();

    await user.click(within(editTicketDialog).getByRole("button", { name: /Save ticket/i }));
    await waitFor(() => expect(mocks.updateTicket).toHaveBeenCalledTimes(1));

    const updatePayload = mocks.updateTicket.mock.calls[0]![2];
    expect(updatePayload.mediaType).toBeUndefined();
    expect(updatePayload.contentBase64).toBeUndefined();
    expect(updatePayload.url).toBeUndefined();
    expect(updatePayload.recipientIds).toEqual([ANA_ID]);

    // Delete ticket via confirmation dialog.
    await user.click(
      within(detail).getByRole("button", { name: /More actions for ticket Mobile Pass/i }),
    );
    const mobilePassActions = within(detail).getByRole("group", {
      name: "Actions for ticket Mobile Pass",
    });
    await user.click(within(mobilePassActions).getByRole("button", { name: /Delete ticket/i }));
    const deleteDialog = await screen.findByRole("dialog", { name: /Delete ticket "Mobile Pass"\?/i });
    await user.click(within(deleteDialog).getByRole("button", { name: /Delete ticket/i }));
    await waitFor(() => expect(mocks.deleteTicket).toHaveBeenCalledWith("trip-porto", "tk-issuer", 5));
  });

  it("enforces role and uploader permissions for viewers and non-uploader recipients", async () => {
    const user = userEvent.setup();
    const createObjectURL = vi.fn(() => "blob:viewer-ticket");
    const revokeObjectURL = vi.fn();
    vi.stubGlobal("URL", Object.assign(URL, { createObjectURL, revokeObjectURL }));

    const viewerSnapshot = makeBaseSnapshot({
      role: "viewer",
      bookings: [
        {
          id: "bk-bolsa",
          title: "Palácio da Bolsa",
          category: "activity",
          stopIds: ["stop-tour"],
          referenceCode: "PB-58291",
          start: { date: "2027-05-15", time: "12:30", timeZone: "Europe/Lisbon" },
        },
      ],
    });

    const { mocks } = renderHarness({
      initialSnapshot: viewerSnapshot,
      currentUserId: SOFIA_ID,
      canEdit: false,
      initialTickets: [
        {
          id: "tk-sofia",
          bookingId: "bk-bolsa",
          uploaderId: ANA_ID,
          label: "Sofia Admission",
          holderIds: [SOFIA_ID],
          recipientIds: [SOFIA_ID],
          mediaType: "application/pdf",
          sizeBytes: 120_000,
        },
      ],
    });

    // Viewer cannot add/edit/delete bookings or upload passes.
    expect(screen.queryByRole("button", { name: /^Add$/i })).not.toBeInTheDocument();

    // Viewer CAN open their explicitly shared pass directly from inline Next pass or from drawer,
    // and CANNOT replace/delete Ana's upload.
    await screen.findByRole("region", { name: "Next pass" });
    await user.click(screen.getByRole("button", { name: /Palácio da Bolsa/i }));
    const detail = screen.getByRole("dialog", { name: /Booking details for Palácio da Bolsa/i });
    const openBtn = await within(detail).findByRole("button", {
      name: /Open Sofia Admission for Sofia Viewer/i,
    });
    expect(
      within(detail).queryByRole("button", { name: /More actions for ticket Sofia Admission/i }),
    ).not.toBeInTheDocument();

    await user.click(openBtn);
    await waitFor(() => expect(mocks.getTicketFile).toHaveBeenCalledWith("trip-porto", "tk-sofia"));
  });

  it("handles offline mode, selectedBookingId sync, and 409 stale_revision recovery without losing drafts", async () => {
    const user = userEvent.setup();
    const { mocks, bumpServerRevision, rerenderWith } = renderHarness({
      selectedBookingId: "bk-past",
    });

    // selectedBookingId auto-expands Past and opens the past booking drawer.
    const pastDetail = await screen.findByRole("dialog", {
      name: /Booking details for Airport Shuttle/i,
    });
    expect(within(pastDetail).getByText("BUS-001")).toBeInTheDocument();
    await user.click(within(pastDetail).getByRole("button", { name: "Close booking details" }));

    // Simulate stale revision when creating a booking via unified Add -> Reservation.
    bumpServerRevision();
    await user.click(screen.getByRole("button", { name: /^Add$/i }));
    await user.click(screen.getByRole("menuitem", { name: /Reservation/i }));
    const dialog = await screen.findByRole("dialog", { name: /Add booking/i });
    await user.type(within(dialog).getByLabelText(/^Title$/i), "Douro River Cruise");
    await user.click(within(dialog).getByRole("button", { name: /Save booking/i }));

    // Draft is preserved and Reload latest recovers cleanly.
    await within(dialog).findByText(/This trip was updated elsewhere/i);
    expect(within(dialog).getByLabelText(/^Title$/i)).toHaveValue("Douro River Cruise");

    await user.click(within(dialog).getByRole("button", { name: /Reload latest/i }));
    await waitFor(() => expect(mocks.getTripSnapshot).toHaveBeenCalledTimes(1));

    await user.click(within(dialog).getByRole("button", { name: /Save booking/i }));
    await waitFor(() => expect(mocks.createBooking).toHaveBeenCalledTimes(2));
    await screen.findByRole("dialog", {
      name: /Booking details for Douro River Cruise/i,
    });

    // Switch offline: banner shown, Add disabled, Copy still works!
    rerenderWith({ online: false });
    expect(screen.getByText(/You are offline\./i)).toBeInTheDocument();
    expect(screen.getByRole("button", { name: /^Add$/i })).toBeDisabled();
  });

  it("supports legacy fallback when snapshot.bookings is omitted and degrades gracefully when tickets return 404", async () => {
    const user = userEvent.setup();
    const legacyStop: ItineraryStop = {
      id: "stop-legacy",
      tripId: "trip-legacy",
      dayDate: "2027-06-01",
      position: 0,
      category: "flight",
      title: "JL 44 to Kansai",
      start: { date: "2027-06-01", time: "08:30", timeZone: "Asia/Tokyo" },
      bookings: [
        {
          id: "ref-jal",
          provider: "Japan Airlines",
          referenceCode: "JAL889",
          url: "https://example.com/jal889",
        },
      ],
      createdAt: "2027-01-01T10:00:00Z",
      updatedAt: "2027-01-01T10:00:00Z",
    };

    const { unmount } = render(
      <TripBookingsTab
        daySlots={[
          { date: "2027-06-01", stops: [legacyStop], dayNumber: 1, isOutsideTripRange: false },
        ]}
        canEdit={true}
        onEditStop={vi.fn()}
        onShowOnMap={vi.fn()}
      />,
    );

    expect(screen.getByText("JAL889")).toBeInTheDocument();
    await user.click(screen.getByRole("button", { name: /JL 44 to Kansai/i }));
    const legacyDetail = screen.getByRole("dialog", { name: /Booking details for JL 44 to Kansai/i });
    expect(within(legacyDetail).getByText("Japan Airlines")).toBeInTheDocument();
    expect(
      within(legacyDetail).getByRole("link", { name: /Open booking link for Japan Airlines/i }),
    ).toHaveAttribute("href", "https://example.com/jal889");
    unmount();

    // Modern bookings snapshot against older server where GET /tickets returns 404.
    renderHarness({
      apiOverrides: {
        listTickets: vi.fn().mockRejectedValue(
          new ApiError({ kind: "not_found", status: 404, code: "http_404", message: "Not found" }),
        ),
      },
    });
    await screen.findByText(/Pass uploads are not enabled on this server version/i);
    const addBtn = screen.getByRole("button", { name: /^Add$/i });
    expect(addBtn).toBeEnabled();
    await user.click(addBtn);
    expect(screen.getByRole("menuitem", { name: /Reservation/i })).toBeInTheDocument();
    expect(screen.queryByRole("menuitem", { name: /File or link/i })).not.toBeInTheDocument();
  });

  it("replaces a ticket file with new ID, validates issuer URLs, and handles 403 revoked open errors", async () => {
    const user = userEvent.setup();
    const createObjectURL = vi.fn(() => "blob:replaced-ticket");
    const revokeObjectURL = vi.fn();
    vi.stubGlobal("URL", Object.assign(URL, { createObjectURL, revokeObjectURL }));

    const { mocks } = renderHarness({
      initialTickets: [
        {
          id: "tk-orig",
          bookingId: "bk-bolsa",
          uploaderId: ANA_ID,
          label: "Boarding Pass",
          holderIds: [ANA_ID],
          recipientIds: [ANA_ID],
          mediaType: "application/pdf",
          sizeBytes: 120_000,
        },
      ],
    });

    await screen.findByRole("region", { name: "Next pass" });
    await user.click(screen.getByRole("button", { name: /Palácio da Bolsa/i }));
    const detail = screen.getByRole("dialog", {
      name: /Booking details for Palácio da Bolsa/i,
    });

    // Replace existing PDF with a JPEG image file.
    await user.click(
      within(detail).getByRole("button", { name: /More actions for ticket Boarding Pass/i }),
    );
    const ticketActions = within(detail).getByRole("group", {
      name: "Actions for ticket Boarding Pass",
    });
    await user.click(
      within(ticketActions).getByRole("button", { name: /Edit sharing or replace/i }),
    );

    const dialog = await screen.findByRole("dialog", { name: "Manage or replace ticket" });
    await user.click(within(dialog).getByRole("radio", { name: /Replace file/i }));
    const fileInput = within(dialog).getByLabelText(/Choose original file/i);
    const jpegFile = new File([new Uint8Array([0xff, 0xd8, 0xff, 0xe0])], "pass.jpg", {
      type: "image/jpeg",
    });
    fireEvent.change(fileInput, { target: { files: [jpegFile] } });
    await within(dialog).findByText(/pass\.jpg/i);

    await user.click(within(dialog).getByRole("button", { name: /Replace ticket/i }));
    await waitFor(() => expect(mocks.updateTicket).toHaveBeenCalledTimes(1));
    expect(mocks.updateTicket.mock.calls[0]![2]).toEqual(
      expect.objectContaining({
        mediaType: "image/jpeg",
        contentBase64: expect.any(String),
      }),
    );

    // Wait for listTickets refresh to pick up the replacement ticket ID and JPEG label.
    await within(detail).findByText(/Boarding Pass · JPEG/i);

    // Now simulate 403 revoked error on getTicketFile when opening the replaced ticket.
    mocks.getTicketFile.mockRejectedValueOnce(
      new ApiError({
        kind: "forbidden",
        status: 403,
        code: "forbidden",
        message: "Access revoked",
      }),
    );
    const listCallsBefore = mocks.listTickets.mock.calls.length;
    await user.click(
      within(detail).getByRole("button", { name: /Open Boarding Pass for Ana Costa/i }),
    );
    const viewerDialog = await screen.findByRole("dialog", { name: /Boarding Pass/i });
    await within(viewerDialog).findByText(/You no longer have permission to open this ticket/i);
    await waitFor(() =>
      expect(mocks.listTickets.mock.calls.length).toBeGreaterThan(listCallsBefore),
    );
    await user.click(within(viewerDialog).getByRole("button", { name: "Done" }));

    // Adding an issuer link ticket rejects javascript: URLs and accepts https:// URLs.
    const ticketsRegion = within(detail).getByRole("region", { name: "Passes" });
    await user.click(within(ticketsRegion).getByRole("button", { name: /Add file or link/i }));
    const issuerDialog = await screen.findByRole("dialog", { name: /Add ticket/i });
    await user.type(within(issuerDialog).getByLabelText(/Ticket label/i), "Wallet Pass");
    await user.click(within(issuerDialog).getByRole("radio", { name: /Issuer link/i }));
    const urlInput = within(issuerDialog).getByLabelText(/Issuer ticket URL/i);
    await user.type(urlInput, "javascript:alert(1)");
    await user.click(within(issuerDialog).getByRole("button", { name: /^Add ticket$/i }));
    await within(issuerDialog).findByText(/Enter a valid http:\/\/ or https:\/\/ link/i);

    await user.clear(urlInput);
    await user.type(urlInput, "https://issuer.example/wallet/42");
    await user.click(within(issuerDialog).getByRole("button", { name: /^Add ticket$/i }));
    await waitFor(() => expect(mocks.createTicket).toHaveBeenCalledTimes(1));
    expect(mocks.createTicket.mock.calls[0]![2]).toEqual(
      expect.objectContaining({
        label: "Wallet Pass",
        url: "https://issuer.example/wallet/42",
      }),
    );
  });

  it("protects hidden and shared passes when the current editor did not upload them", async () => {
    const user = userEvent.setup();

    // João (editor, NOT uploader of Ana's private ticket) views a booking that has a hidden ticket from Ana
    // plus a shared ticket from Ana on another booking.
    renderHarness({
      currentUserId: JOAO_ID,
      initialSnapshot: makeBaseSnapshot({
        role: "editor",
        bookings: [
          {
            id: "bk-hidden-ticket",
            title: "Private Museum",
            category: "activity",
            stopIds: [],
            start: { date: "2027-05-15", time: "10:00", timeZone: "Europe/Lisbon" },
          },
          {
            id: "bk-shared-ticket",
            title: "Shared Tour",
            category: "activity",
            stopIds: [],
            start: { date: "2027-05-15", time: "14:00", timeZone: "Europe/Lisbon" },
          },
        ],
      }),
      initialTickets: [
        // Hidden from João (uploader=Ana, recipients=[Ana])
        {
          id: "tk-hidden",
          bookingId: "bk-hidden-ticket",
          uploaderId: ANA_ID,
          label: "Ana Private Pass",
          holderIds: [ANA_ID],
          recipientIds: [ANA_ID],
          mediaType: "application/pdf",
        },
        // Shared with João (uploader=Ana, recipients=[Joao])
        {
          id: "tk-for-joao",
          bookingId: "bk-shared-ticket",
          uploaderId: ANA_ID,
          label: "Tour Entry",
          holderIds: [JOAO_ID],
          recipientIds: [JOAO_ID],
          mediaType: "application/pdf",
        },
      ],
    });

    await screen.findByRole("region", { name: "Next pass" });

    // On Shared Tour, João (editor, recipient) can open Ana's ticket but cannot replace/delete it.
    await user.click(screen.getByRole("button", { name: /Shared Tour/i }));
    const sharedDetail = screen.getByRole("dialog", {
      name: /Booking details for Shared Tour/i,
    });
    expect(
      within(sharedDetail).getByRole("button", { name: /Open Tour Entry for João Silva/i }),
    ).toBeInTheDocument();
    expect(
      within(sharedDetail).queryByRole("button", { name: /More actions for ticket Tour Entry/i }),
    ).not.toBeInTheDocument();
    await user.click(within(sharedDetail).getByRole("button", { name: "Close booking details" }));

    // On Private Museum, João sees 0 visible tickets, attempts delete, and server refuses with 409 booking_has_tickets.
    await user.click(screen.getByRole("button", { name: /Private Museum/i }));
    const privateDetail = screen.getByRole("dialog", {
      name: /Booking details for Private Museum/i,
    });
    await user.click(
      within(privateDetail).getByRole("button", { name: /More actions for Private Museum/i }),
    );
    await user.click(within(privateDetail).getByRole("button", { name: /Delete booking/i }));
    const confirmDelete = await screen.findByRole("dialog", { name: /Delete "Private Museum"\?/i });
    await user.click(within(confirmDelete).getByRole("button", { name: /Delete booking/i }));
    await within(confirmDelete).findByText(
      /Delete all tickets on this booking before removing the booking/i,
    );
    await user.click(within(confirmDelete).getByRole("button", { name: "Cancel" }));
    await user.click(within(privateDetail).getByRole("button", { name: "Close booking details" }));
  });

  it("retries a failed pass upload without separately creating its booking", async () => {
    const user = userEvent.setup();
    const { mocks } = renderHarness({
      currentUserId: JOAO_ID,
      initialSnapshot: makeBaseSnapshot({ role: "editor", bookings: [] }),
    });
    mocks.createTicket.mockRejectedValueOnce(
      new ApiError({ kind: "server", status: 500, code: "http_500", message: "Upload failed" }),
    );

    await user.click(screen.getByRole("button", { name: /^Add$/i }));
    await user.click(screen.getByRole("menuitem", { name: /File or link/i }));
    const quickDialog = await screen.findByRole("dialog", { name: /Add ticket/i });
    await user.selectOptions(within(quickDialog).getByLabelText(/^Booking$/i), "__new_booking__");
    fireEvent.change(within(quickDialog).getByLabelText(/Booking title/i), {
      target: { value: "Fado Concert" },
    });
    fireEvent.change(within(quickDialog).getByLabelText(/Ticket label/i), {
      target: { value: "Front Row" },
    });
    await user.click(within(quickDialog).getByRole("radio", { name: /Issuer link/i }));
    fireEvent.change(within(quickDialog).getByLabelText(/Issuer ticket URL/i), {
      target: { value: "https://fado.example/ticket/1" },
    });

    await user.click(within(quickDialog).getByRole("button", { name: /^Add ticket$/i }));
    await within(quickDialog).findByText("Upload failed");
    expect(mocks.createBooking).not.toHaveBeenCalled();
    expect(screen.queryByRole("dialog", { name: /Fado Concert/i })).not.toBeInTheDocument();

    await user.click(within(quickDialog).getByRole("button", { name: /^Add ticket$/i }));
    await waitFor(() => expect(mocks.createTicket).toHaveBeenCalledTimes(2));
    expect(mocks.createTicket.mock.calls[0]).toEqual(mocks.createTicket.mock.calls[1]);
    expect(mocks.createBooking).not.toHaveBeenCalled();
    await screen.findByRole("dialog", { name: /Fado Concert/i });
  });

  it("associates or updates itinerary stops directly when editing an existing ticket", async () => {
    const user = userEvent.setup();
    const { mocks } = renderHarness({
      initialTickets: [
        {
          id: "tk-edit-stops",
          bookingId: "bk-bolsa",
          uploaderId: ANA_ID,
          label: "Tour Pass",
          holderIds: [ANA_ID],
          recipientIds: [ANA_ID],
          url: "https://issuer.example/tour-pass",
        },
      ],
    });

    await screen.findByRole("region", { name: "Next pass" });
    await user.click(screen.getByRole("button", { name: /Palácio da Bolsa/i }));
    const detail = screen.getByRole("dialog", {
      name: /Booking details for Palácio da Bolsa/i,
    });
    await user.click(
      within(detail).getByRole("button", { name: /More actions for ticket Tour Pass/i }),
    );
    const ticketActions = within(detail).getByRole("group", {
      name: "Actions for ticket Tour Pass",
    });
    await user.click(
      within(ticketActions).getByRole("button", { name: /Edit sharing or replace/i }),
    );

    const dialog = await screen.findByRole("dialog", { name: /Manage or replace ticket/i });
    const segment = within(dialog).getByRole("combobox", { name: /Segment, stay, or visit/i });
    await user.selectOptions(segment, "stop:stop-out-flight");
    await user.click(within(dialog).getByRole("button", { name: /Save ticket/i }));

    await waitFor(() => expect(mocks.updateTicket).toHaveBeenCalledTimes(1));
    expect(mocks.updateBooking).not.toHaveBeenCalled();
    expect(mocks.updateTicket).toHaveBeenCalledWith(
      "trip-porto",
      "tk-edit-stops",
      expect.objectContaining({
        expectedRevision: 4,
        relevance: expect.objectContaining({ stopId: "stop-out-flight" }),
      }),
    );
  });

  it("shows a labeled chooser distinguishing originals from issuer links and lets owners delete unavailable uploads", async () => {
    const user = userEvent.setup();
    const { mocks } = renderHarness({
      initialTickets: [
        {
          id: "tk-file",
          bookingId: "bk-flight",
          uploaderId: ANA_ID,
          label: "Boarding PDF",
          holderIds: [ANA_ID],
          recipientIds: [ANA_ID],
          stopId: "stop-return-flight",
          mediaType: "application/pdf",
          sizeBytes: 2048,
        },
        {
          id: "tk-issuer",
          bookingId: "bk-flight",
          uploaderId: ANA_ID,
          label: "Airline wallet link",
          holderIds: [ANA_ID],
          recipientIds: [ANA_ID],
          stopId: "stop-return-flight",
          url: "https://issuer.example/boarding",
        },
      ],
    });

    const nextCard = await screen.findByRole("region", { name: "Next pass" });
    expect(within(nextCard).getByText(/2 matching passes/)).toBeInTheDocument();
    await user.click(within(nextCard).getByRole("button", { name: "Choose pass" }));

    const chooser = await screen.findByRole("dialog", { name: "Choose pass" });
    expect(within(chooser).getByRole("button", { name: /Boarding PDF.*Original PDF/i })).toBeInTheDocument();
    expect(within(chooser).getByRole("link", { name: /Airline wallet link.*Issuer link \(external\)/i })).toBeInTheDocument();
    await user.click(within(chooser).getByRole("button", { name: /Close/i }));

    await user.click(screen.getByRole("button", { name: /Lisbon to Paris/i }));
    const detail = screen.getByRole("dialog", { name: /Booking details for Lisbon to Paris/i });
    await user.click(within(detail).getByRole("button", { name: "Delete unavailable uploads" }));
    const confirm = await screen.findByRole("dialog", { name: "Delete unavailable uploads?" });
    await user.click(within(confirm).getByRole("button", { name: "Delete uploads" }));

    await waitFor(() =>
      expect(mocks.archiveUnavailableTickets).toHaveBeenCalledWith("trip-porto", "bk-flight", 4),
    );
  });

  it("hides the Mine filter when it would not narrow the bookings list", async () => {
    renderHarness({
      initialSnapshot: makeBaseSnapshot({
        bookings: [
          {
            id: "bk-only-mine",
            title: "Palácio da Bolsa",
            category: "activity",
            stopIds: ["stop-tour"],
            start: { date: "2027-05-15", time: "12:30", timeZone: "Europe/Lisbon" },
          },
        ],
      }),
      initialTickets: [
        {
          id: "tk-solo",
          bookingId: "bk-only-mine",
          uploaderId: ANA_ID,
          label: "Admission",
          holderIds: [ANA_ID],
          recipientIds: [ANA_ID],
          mediaType: "application/pdf",
        },
      ],
    });

    await screen.findByRole("region", { name: "Next pass" });
    expect(screen.queryByRole("button", { name: "Mine" })).not.toBeInTheDocument();
    expect(screen.queryByRole("button", { name: "All" })).not.toBeInTheDocument();
  });
});
