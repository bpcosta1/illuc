import { useState } from "react";
import { render, screen, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { describe, expect, it, vi } from "vitest";
import { TimeZoneCombobox } from "./TimeZoneCombobox";

function ComboboxHarness({
  initialValue = "Europe/Lisbon",
  referenceDate = "2026-07-15",
  onSubmitSpy,
}: {
  initialValue?: string;
  referenceDate?: string | null;
  onSubmitSpy?: () => void;
}) {
  const [value, setValue] = useState(initialValue);
  return (
    <form
      onSubmit={(e) => {
        e.preventDefault();
        onSubmitSpy?.();
      }}
    >
      <label htmlFor="tz-test">Home time zone</label>
      <TimeZoneCombobox
        id="tz-test"
        value={value}
        onChange={setValue}
        referenceDate={referenceDate}
      />
      <output data-testid="committed-value">{value}</output>
      <button type="submit">Submit</button>
    </form>
  );
}

describe("TimeZoneCombobox", () => {
  it("shows friendly label, IANA ID, and date-aware UTC offset and selects Warsaw on 'Pol'", async () => {
    const user = userEvent.setup();
    render(<ComboboxHarness initialValue="Europe/Lisbon" referenceDate="2026-07-15" />);

    const input = screen.getByRole("combobox", { name: /Home time zone/i });
    expect(input).toHaveValue("Lisbon, Portugal");
    expect(screen.getByText("Europe/Lisbon", { selector: ".tz-selected-caption span" })).toBeInTheDocument();

    await user.click(input);
    await user.clear(input);
    await user.type(input, "Pol");

    const listbox = await screen.findByRole("listbox", { name: /Time zones/i });
    const options = within(listbox).getAllByRole("option");
    expect(options[0]).toHaveTextContent("Warsaw, Poland");
    expect(options[0]).toHaveTextContent("Europe/Warsaw");
    expect(options[0]).toHaveTextContent("UTC+2");

    await user.click(options[0]!);
    expect(screen.getByTestId("committed-value")).toHaveTextContent("Europe/Warsaw");
    expect(input).toHaveValue("Warsaw, Poland");
    expect(screen.queryByRole("listbox")).not.toBeInTheDocument();
  });

  it("supports keyboard navigation, Enter without submitting form, Escape restore, and clear", async () => {
    const user = userEvent.setup();
    const onSubmitSpy = vi.fn();
    render(
      <ComboboxHarness
        initialValue="Europe/Lisbon"
        referenceDate="2026-01-15"
        onSubmitSpy={onSubmitSpy}
      />,
    );

    const input = screen.getByRole("combobox", { name: /Home time zone/i });
    await user.click(input);
    await user.clear(input);
    await user.type(input, "Pol");

    // Escape restores the last valid value and closes listbox
    await user.keyboard("{Escape}");
    expect(screen.queryByRole("listbox")).not.toBeInTheDocument();
    expect(screen.getByTestId("committed-value")).toHaveTextContent("Europe/Lisbon");
    expect(input).toHaveValue("Lisbon, Portugal");

    // Clear button clears the value and opens options ready to search
    await user.click(screen.getByRole("button", { name: /Clear time zone/i }));
    expect(screen.getByTestId("committed-value")).toHaveTextContent("");
    expect(input).toHaveValue("");
    expect(screen.getByRole("listbox")).toBeInTheDocument();

    // Type "Warszawa" and select with ArrowDown / Enter (must not submit parent form)
    await user.type(input, "Warszawa");
    const listbox = screen.getByRole("listbox");
    const firstOpt = within(listbox).getAllByRole("option")[0]!;
    expect(firstOpt).toHaveTextContent("Warsaw, Poland");
    expect(firstOpt).toHaveTextContent("UTC+1");

    await user.keyboard("{Enter}");
    expect(onSubmitSpy).not.toHaveBeenCalled();
    expect(screen.getByTestId("committed-value")).toHaveTextContent("Europe/Warsaw");
    expect(input).toHaveValue("Warsaw, Poland");
  });

  it("accepts direct canonical IANA typing case-insensitively", async () => {
    const user = userEvent.setup();
    render(<ComboboxHarness initialValue="" referenceDate="2026-07-15" />);

    const input = screen.getByRole("combobox", { name: /Home time zone/i });
    await user.type(input, "asia/tokyo");
    expect(screen.getByTestId("committed-value")).toHaveTextContent("Asia/Tokyo");
  });
});
