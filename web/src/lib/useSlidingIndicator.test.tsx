import { useRef, useState } from "react";
import { render, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { describe, expect, it } from "vitest";
import { useSlidingIndicator } from "./useSlidingIndicator";

function TabsFixture({ fixedWidth }: { fixedWidth?: number }) {
  const [active, setActive] = useState("plan");
  const containerRef = useRef<HTMLDivElement>(null);
  const indicator = useSlidingIndicator({
    containerRef,
    activeSelector: '[role="tab"][aria-selected="true"]',
    activeKey: active,
    fixedWidth,
  });

  return (
    <div ref={containerRef} role="tablist">
      {["plan", "saved", "bookings"].map((tab) => (
        <button
          key={tab}
          type="button"
          role="tab"
          aria-selected={active === tab}
          onClick={() => setActive(tab)}
        >
          {tab}
        </button>
      ))}
      <span
        data-testid="indicator"
        data-ready={indicator.ready || undefined}
        data-animated={indicator.animated || undefined}
        style={indicator.style}
      />
    </div>
  );
}

describe("useSlidingIndicator", () => {
  it("positions the indicator beneath the active tab and glides when switching tabs", async () => {
    const user = userEvent.setup();
    render(<TabsFixture fixedWidth={44} />);

    const tabs = screen.getAllByRole("tab");
    tabs.forEach((tab, index) => {
      Object.defineProperty(tab, "offsetLeft", { configurable: true, value: index * 100 });
      Object.defineProperty(tab, "offsetWidth", { configurable: true, value: 100 });
    });

    // Trigger resize measurement with mocked geometry
    window.dispatchEvent(new Event("resize"));

    const indicator = screen.getByTestId("indicator");
    await waitFor(() => {
      expect(indicator).toHaveAttribute("data-ready", "true");
      expect(indicator).toHaveStyle({ width: "44px", transform: "translate3d(28px, 0, 0)" });
    });

    await user.click(tabs[2]!);
    await waitFor(() => {
      expect(indicator).toHaveAttribute("data-animated", "true");
      expect(indicator).toHaveStyle({ width: "44px", transform: "translate3d(228px, 0, 0)" });
    });
  });
});
