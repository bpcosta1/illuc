import { render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { describe, expect, it, vi } from "vitest";
import type { TripSnapshot } from "../../api/types";
import { TripMembersPopover } from "./TripMembersPopover";

const api = vi.hoisted(() => ({
  listTripMembers: vi.fn(),
  listTripInvitations: vi.fn(),
  createTripInvitation: vi.fn(),
  removeTripMember: vi.fn(),
}));

vi.mock("../../lib/auth", () => ({
  useAuth: () => ({
    api,
    user: { id: "owner-1", username: "ana", displayName: "Ana Costa" },
  }),
}));

describe("TripMembersPopover", () => {
  it("defaults new invitations to Viewer, explains account requirements, and confirms removal with simultaneous link revocation", async () => {
    const user = userEvent.setup();
    const trip: TripSnapshot["trip"] = {
      id: "trip-1",
      title: "Porto",
      revision: 1,
      role: "owner",
      memberCount: 2,
      createdAt: "",
      updatedAt: "",
    };
    api.listTripMembers.mockResolvedValue({
      tripId: trip.id,
      myRole: "owner",
      members: [
        { user: { id: "owner-1", username: "ana", displayName: "Ana Costa" }, role: "owner", joinedAt: "2027-01-01T00:00:00Z" },
        { user: { id: "member-2", username: "joao", displayName: "João Silva" }, role: "editor", joinedAt: "2027-01-02T00:00:00Z" },
      ],
      pendingInvitations: [],
    });
    api.listTripInvitations.mockResolvedValue({ invitations: [] });
    api.createTripInvitation.mockResolvedValue({
      invitation: {
        id: "inv-1",
        tripId: trip.id,
        role: "viewer",
        expiresAt: "2027-02-01T00:00:00Z",
        usesCount: 0,
        createdAt: "2027-01-25T00:00:00Z",
      },
      token: "illuc_trip_abc",
      invitePath: "/join/illuc_trip_abc",
    });
    api.removeTripMember.mockResolvedValue(undefined);

    render(
      <TripMembersPopover
        trip={trip}
        open={true}
        onOpenChange={vi.fn()}
        onMembershipChanged={vi.fn()}
        onLeftTrip={vi.fn()}
      />,
    );

    const dialog = await screen.findByRole("dialog", { name: "Trip members" });
    const roleGroup = within(dialog).getByRole("group", { name: "Invite link permission" });
    expect(within(roleGroup).getByRole("button", { name: "Viewer" })).toHaveAttribute("aria-pressed", "true");
    expect(within(roleGroup).getByRole("button", { name: "Editor" })).toHaveAttribute("aria-pressed", "false");
    expect(
      within(dialog).getByText(/existing Illuc users to join as Viewer\. New accounts can only be invited from global Settings\./i),
    ).toBeInTheDocument();

    await user.click(within(dialog).getByRole("button", { name: /Create link/i }));
    await waitFor(() =>
      expect(api.createTripInvitation).toHaveBeenCalledWith(trip.id, { role: "viewer", expiresInDays: 7 }),
    );

    const joaoRow = within(dialog).getByText("João Silva").closest("li")!;
    await user.click(within(joaoRow).getByRole("button", { name: "Editor" }));
    expect(within(dialog).queryByRole("menuitem", { name: /Make owner/i })).not.toBeInTheDocument();
    await user.click(within(dialog).getByRole("menuitem", { name: /Remove from trip/i }));

    const confirm = await within(dialog).findByRole("alertdialog", { name: "Confirm member removal" });
    const revokeCheckbox = within(confirm).getByRole("checkbox", { name: /Revoke all current trip-join links/i });
    expect(revokeCheckbox).toBeChecked();

    await user.click(within(confirm).getByRole("button", { name: "Remove member" }));
    await waitFor(() => expect(api.removeTripMember).toHaveBeenCalledWith(trip.id, "member-2", true));
  });
});
