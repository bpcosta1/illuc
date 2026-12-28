import { useState } from "react";
import { render, screen, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { describe, expect, it } from "vitest";
import { DateRangeField } from "./DateRangePicker";

function ControlledRange({ initialStart = "", initialEnd = "" }: { initialStart?: string; initialEnd?: string }) {
  const [range, setRange] = useState({ startDate: initialStart, endDate: initialEnd });
  return (
    <DateRangeField
      label="Dates"
      startDate={range.startDate}
      endDate={range.endDate}
      onChange={setRange}
    />
  );
}

describe("DateRangeField", () => {
  it("opens a range calendar from a single field, highlights hovered range, and commits start and end dates", async () => {
    const user = userEvent.setup();
    render(<ControlledRange initialStart="2027-05-14" initialEnd="2027-05-18" />);

    const trigger = screen.getByRole("button", { name: /^Dates$/i });
    expect(trigger).toHaveTextContent(/May 14/i);
    expect(trigger).toHaveTextContent(/5 days/i);

    await user.click(trigger);
    const popover = await screen.findByRole("dialog", { name: /Choose dates/i });

    // Pick May 10 as start date, hover over May 13, verify intermediate days are highlighted, then click May 13
    const grid = within(popover).getByRole("grid");
    const day10 = within(grid).getByRole("button", { name: /May 10, 2027/i });
    const day11 = within(grid).getByRole("button", { name: /May 11, 2027/i });
    const day12 = within(grid).getByRole("button", { name: /May 12, 2027/i });
    const day13 = within(grid).getByRole("button", { name: /May 13, 2027/i });

    await user.click(day10);
    await user.hover(day13);

    expect(day10).toHaveAttribute("data-selection-start", "true");
    expect(day11).toHaveAttribute("data-selected", "true");
    expect(day12).toHaveAttribute("data-selected", "true");
    expect(day13).toHaveAttribute("data-selection-end", "true");

    await user.click(day13);

    expect(screen.queryByRole("dialog", { name: /Choose dates/i })).not.toBeInTheDocument();
    expect(trigger).toHaveTextContent(/May 10/i);
    expect(trigger).toHaveTextContent(/May 13/i);
    expect(trigger).toHaveTextContent(/4 days/i);

    // Clear dates via inline clear button
    await user.click(screen.getByRole("button", { name: "Clear dates" }));
    expect(trigger).toHaveTextContent(/Select start and end dates/i);
  });
});
