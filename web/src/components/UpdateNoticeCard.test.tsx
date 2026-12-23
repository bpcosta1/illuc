import { render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { describe, expect, it, vi } from "vitest";
import type { UpdateStatus } from "../api/types";
import { UPDATE_COMMAND } from "../lib/updates";
import { UpdateNoticeCard } from "./UpdateNoticeCard";

describe("UpdateNoticeCard", () => {
  it("matches the update notice hierarchy for a floating channel release", () => {
    const update: UpdateStatus = {
      installedVersion: "1.2.0",
      latestVersion: "1.3.0",
      status: "available",
      channel: "latest",
      pinned: false,
      releaseUrl: "https://github.com/example/illuc/releases/tag/v1.3.0",
      checkedAt: "2026-10-01T12:00:00Z",
    };

    render(<UpdateNoticeCard update={update} />);

    expect(screen.getByRole("heading", { name: "Software updates" })).toBeInTheDocument();
    expect(screen.getByText("Installed version: v1.2.0")).toBeInTheDocument();
    expect(screen.getByText("Update available")).toBeInTheDocument();
    expect(screen.getByText("Illuc v1.3.0")).toBeInTheDocument();
    expect(screen.getByText("A new stable release is available.")).toBeInTheDocument();
    expect(screen.getByText("To update your self-hosted instance, run:")).toBeInTheDocument();
    expect(screen.getByText(UPDATE_COMMAND)).toBeInTheDocument();

    const releaseLink = screen.getByRole("link", { name: /Release notes/i });
    expect(releaseLink).toHaveAttribute(
      "href",
      "https://github.com/example/illuc/releases/tag/v1.3.0",
    );
  });

  it("explains manual tag/digest adjustment before pull/up when pinned", () => {
    const update: UpdateStatus = {
      installedVersion: "1.2.0",
      latestVersion: "1.3.0",
      status: "available",
      channel: "1.2.0",
      pinned: true,
    };

    render(<UpdateNoticeCard update={update} />);

    expect(
      screen.getByText(
        /pinned image tag or digest\. Update your Compose image reference to v1\.3\.0 first, then run:/i,
      ),
    ).toBeInTheDocument();
    expect(screen.getByText(UPDATE_COMMAND)).toBeInTheDocument();
    expect(screen.queryByRole("link", { name: /Release notes/i })).not.toBeInTheDocument();
  });

  it("ignores unsafe release URLs", () => {
    const update: UpdateStatus = {
      installedVersion: "1.2.0",
      latestVersion: "1.3.0",
      status: "available",
      channel: "1.2",
      pinned: false,
      releaseUrl: "javascript:alert(1)",
    };

    render(<UpdateNoticeCard update={update} />);
    expect(screen.queryByRole("link")).not.toBeInTheDocument();
  });

  it("copies the exact literal update command and shows confirmation", async () => {
    const user = userEvent.setup();
    const writeText = vi.fn().mockResolvedValue(undefined);
    Object.defineProperty(navigator, "clipboard", {
      configurable: true,
      value: { writeText },
    });

    render(
      <UpdateNoticeCard
        update={{
          installedVersion: "1.2.0",
          latestVersion: "1.3.0",
          status: "available",
          channel: "latest",
          pinned: false,
        }}
      />,
    );

    await user.click(screen.getByRole("button", { name: /Copy update command/i }));
    expect(writeText).toHaveBeenCalledWith("docker compose pull && docker compose up -d");
    expect(screen.getByRole("button", { name: /Copy update command/i })).toHaveTextContent("Copied");
  });

  it("falls back gracefully without claiming copied when clipboard copy fails", async () => {
    const user = userEvent.setup();
    Object.defineProperty(navigator, "clipboard", {
      configurable: true,
      value: { writeText: vi.fn().mockRejectedValue(new Error("denied")) },
    });
    const execCommand = vi.fn().mockReturnValue(false);
    Object.defineProperty(document, "execCommand", {
      configurable: true,
      value: execCommand,
    });

    try {
      render(
        <UpdateNoticeCard
          update={{
            installedVersion: "1.2.0",
            latestVersion: "1.3.0",
            status: "available",
            channel: "latest",
            pinned: false,
          }}
        />,
      );

      await user.click(screen.getByRole("button", { name: /Copy update command/i }));
      expect(execCommand).toHaveBeenCalledWith("copy");
      expect(screen.getByText(/Could not copy automatically/i)).toBeInTheDocument();
      expect(screen.getByRole("button", { name: /Copy update command/i })).toHaveTextContent("Copy");
    } finally {
      delete (document as unknown as Record<string, unknown>).execCommand;
    }
  });

  it.each(["current", "disabled", "unavailable", "checking"] as const)(
    "renders nothing when status is %s",
    (status) => {
      const { container } = render(
        <UpdateNoticeCard
          update={{
            installedVersion: "1.2.0",
            latestVersion: "1.3.0",
            status,
            channel: "latest",
            pinned: false,
          }}
        />,
      );

      expect(container).toBeEmptyDOMElement();
    },
  );
});
