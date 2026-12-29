import { render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { describe, expect, it } from "vitest";
import { App } from "../../App";
import { installMockApi } from "./fixtures/installMockApi";

describe("App authentication and initial setup", () => {
  it("distinguishes connection failures from wrong passwords, signs in, shows empty journal, and signs out", async () => {
    const user = userEvent.setup();
    const { state } = installMockApi({ networkDown: true });

    render(<App />);

    // Connection failure shown distinctly from wrong password
    await screen.findByText(/Server unreachable/i);
    expect(screen.getByAltText(/Sunlit coastal hills/i)).toBeInTheDocument();

    // Bring server online and retry
    state.networkDown = false;
    await user.click(screen.getByRole("button", { name: /Retry/i }));
    await screen.findByText(/Connected to Illuc v0.1.0/i);

    // Wrong password shows auth error (not server unreachable)
    const usernameInput = screen.getByLabelText(/^Username$/i);
    const passwordInput = screen.getByLabelText(/^Password$/i);
    await user.type(usernameInput, "admin");
    await user.type(passwordInput, "wrong-pass");
    await user.click(screen.getByRole("button", { name: /^Sign in$/i }));
    await screen.findByText(/Wrong username or password/i);

    // Correct credentials open empty journal with "Where to next?" and no fake trips
    await user.clear(passwordInput);
    await user.type(passwordInput, "household-secret");
    await user.click(screen.getByRole("button", { name: /^Sign in$/i }));

    await screen.findByRole("heading", { name: /Where to next\?/i });
    expect(window.localStorage.getItem("illuc.sessionToken")).toBe("tok-live-1");

    window.sessionStorage.setItem("illuc.draft.trip.new", "private");
    await user.click(screen.getByRole("button", { name: /Sign out/i }));
    await screen.findByRole("heading", { name: /Sign in to Illuc/i });
    expect(window.sessionStorage.getItem("illuc.draft.trip.new")).toBeNull();
    expect(window.localStorage.getItem("illuc.sessionToken")).toBeNull();
  });

  it("completes initial administrator setup when needsSetup is true", async () => {
    const user = userEvent.setup();
    installMockApi({ needsSetup: true, setupToken: "setup-secret-999" });

    render(<App />);
    await screen.findByRole("heading", { name: /Set up Illuc/i });

    await user.type(screen.getByLabelText(/Setup token/i), "setup-secret-999");
    await user.type(screen.getByLabelText(/Administrator username/i), "bruno");
    await user.type(screen.getByLabelText(/Display name/i), "Bruno Costa");
    await user.type(screen.getByLabelText(/^Password$/i), "strong-password-123");
    await user.type(screen.getByLabelText(/Confirm password/i), "strong-password-123");
    await user.click(screen.getByRole("button", { name: /Create administrator account/i }));

    await screen.findByRole("heading", { name: /Where to next\?/i });
    expect(window.localStorage.getItem("illuc.sessionToken")).toBe("tok-live-1");
  });
});
