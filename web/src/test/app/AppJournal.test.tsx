import { render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { describe, expect, it } from "vitest";
import { App } from "../../App";
import type { ItineraryStop, Trip } from "../../api/types";
import { installMockApi } from "./fixtures/installMockApi";

describe("App trip journal", () => {
  it("features the next trip and keeps past trips behind a date filter", async () => {
    const user = userEvent.setup();
    const trips = new Map<string, { trip: Trip; stops: ItineraryStop[] }>();
    for (const [title, date] of [["Kyoto", "2099-12-01"], ["Porto", "2099-06-01"], ["Rome", "2001-01-01"]] as const) {
      trips.set(title, { stops: [], trip: {
        id: title, title, startDate: date, endDate: date, revision: 1, role: "owner", memberCount: 1,
        createdAt: "2001-01-01T10:00:00Z", updatedAt: "2001-01-01T10:00:00Z",
      } });
    }
    installMockApi({ trips });
    window.localStorage.setItem("illuc.sessionToken", "tok-live-1");
    render(<App />);
    expect(await screen.findByRole("button", { name: /Next trip Porto/ })).toBeVisible();
    expect(screen.queryByText("Rome")).not.toBeInTheDocument();
    await user.click(screen.getByRole("button", { name: "Past 1" }));
    expect(screen.getByText("Rome")).toBeVisible();
    expect(screen.queryByText("Porto")).not.toBeInTheDocument();
  });
});
