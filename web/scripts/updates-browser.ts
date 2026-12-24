import assert from "node:assert/strict";
import { createServer } from "node:http";
import { readFile } from "node:fs/promises";
import { extname, join, resolve } from "node:path";
import { fileURLToPath } from "node:url";
import { chromium, type Page } from "playwright";

const scriptDir = fileURLToPath(new URL(".", import.meta.url));
const distDir = resolve(scriptDir, "../dist");
const screenshotDir = process.env.ILLUC_SCREENSHOTS;

const MIME_TYPES: Record<string, string> = {
  ".html": "text/html; charset=utf-8",
  ".js": "text/javascript; charset=utf-8",
  ".css": "text/css; charset=utf-8",
  ".svg": "image/svg+xml",
  ".png": "image/png",
  ".json": "application/json; charset=utf-8",
  ".ico": "image/x-icon",
};

async function startStaticServer() {
  const server = createServer(async (req, res) => {
    const reqUrl = new URL(req.url ?? "/", "http://127.0.0.1");
    const safePath = reqUrl.pathname === "/" ? "/index.html" : reqUrl.pathname;
    const candidate = resolve(distDir, `.${safePath}`);
    const filePath = candidate.startsWith(distDir) ? candidate : join(distDir, "index.html");

    try {
      const data = await readFile(filePath);
      const mime = MIME_TYPES[extname(filePath)] ?? "application/octet-stream";
      res.writeHead(200, { "Content-Type": mime });
      res.end(data);
    } catch {
      const indexHtml = await readFile(join(distDir, "index.html"));
      res.writeHead(200, { "Content-Type": "text/html; charset=utf-8" });
      res.end(indexHtml);
    }
  });

  await new Promise<void>((resolveListen) => server.listen(0, "127.0.0.1", resolveListen));
  const address = server.address();
  assert(address && typeof address === "object", "Static server failed to bind");
  return {
    server,
    baseUrl: `http://127.0.0.1:${address.port}`,
  };
}

interface MockScenario {
  updatesStatus: number;
  updatesBody: unknown;
}

async function installMockRoutes(page: Page, getScenario: () => MockScenario) {
  const trip = {
    id: "11111111-1111-4111-8111-111111111111",
    title: "Autumn in Kyoto",
    description: "Temples, markets, and coastal train rides",
    startDate: "2027-10-10",
    endDate: "2027-10-14",
    homeTimeZone: "Asia/Tokyo",
    stopCount: 3,
    revision: 1,
    createdAt: "2026-10-01T10:00:00Z",
    updatedAt: "2026-10-01T10:00:00Z",
    role: "owner",
    memberCount: 1,
  };

  await page.route("**/api/v1/**", async (route) => {
    const reqUrl = new URL(route.request().url());
    const pathname = reqUrl.pathname;

    if (pathname === "/api/v1/info") {
      await route.fulfill({
        status: 200,
        contentType: "application/json",
        body: JSON.stringify({
          name: "Illuc",
          version: "1.2.0",
          apiVersions: ["v1"],
          authMode: "accounts",
          singleHousehold: false,
          needsSetup: false,
          registrationMode: "invite_only",
        }),
      });
      return;
    }

    if (pathname === "/api/v1/auth/session") {
      await route.fulfill({
        status: 200,
        contentType: "application/json",
        body: JSON.stringify({
          sessionId: "sess-1",
          deviceName: "Playwright QA",
          createdAt: "2026-10-01T10:00:00Z",
          lastUsedAt: "2026-10-01T10:05:00Z",
          expiresAt: "2026-11-01T10:00:00Z",
          current: true,
          user: {
            id: "u-admin",
            username: "admin",
            displayName: "Admin",
            role: "admin",
            status: "active",
            createdAt: "2026-10-01T10:00:00Z",
          },
        }),
      });
      return;
    }

    if (pathname === "/api/v1/trips") {
      await route.fulfill({
        status: 200,
        contentType: "application/json",
        body: JSON.stringify({ trips: [trip] }),
      });
      return;
    }

    if (pathname === `/api/v1/trips/${trip.id}`) {
      await route.fulfill({
        status: 200,
        contentType: "application/json",
        body: JSON.stringify({
          trip,
          days: [{ date: "2027-10-10", stops: [] }],
          snapshotVersion: 1,
          generatedAt: "2026-10-01T10:00:00Z",
        }),
      });
      return;
    }

    if (pathname === "/api/v1/updates") {
      const scenario = getScenario();
      await route.fulfill({
        status: scenario.updatesStatus,
        contentType: "application/json",
        body: JSON.stringify(scenario.updatesBody),
      });
      return;
    }

    await route.fulfill({
      status: 404,
      contentType: "application/json",
      body: JSON.stringify({ code: "not_found", message: "Not found" }),
    });
  });
}

async function inspectLayout(page: Page, name: string) {
  if (screenshotDir) {
    await page.screenshot({
      path: `${screenshotDir}/${name}.png`,
      fullPage: true,
      animations: "disabled",
    });
  }
  const noOverflow = await page.evaluate(
    () => document.documentElement.scrollWidth <= window.innerWidth,
  );
  assert(noOverflow, `Horizontal overflow detected in ${name}`);
}

const { server, baseUrl } = await startStaticServer();
const browser = await chromium.launch();

try {
  const context = await browser.newContext({
    viewport: { width: 1360, height: 850 },
    permissions: ["clipboard-read", "clipboard-write"],
  });
  const page = await context.newPage();
  page.setDefaultTimeout(7500);

  const pageErrors: Error[] = [];
  page.on("pageerror", (error) => pageErrors.push(error));

  let scenario: MockScenario = {
    updatesStatus: 200,
    updatesBody: {
      installedVersion: "1.2.0",
      latestVersion: "1.3.0",
      status: "available",
      channel: "latest",
      pinned: false,
      releaseUrl: "https://github.com/example/illuc/releases/tag/v1.3.0",
      checkedAt: "2026-10-01T12:00:00Z",
    },
  };

  await installMockRoutes(page, () => scenario);

  await page.addInitScript(() => {
    window.localStorage.setItem("illuc.sessionToken", "tok-qa-1");
  });

  // 1. Desktop light mode - available floating channel
  await page.addInitScript(() => {
    window.localStorage.setItem("illuc.theme", "light");
  });
  await page.goto(baseUrl);
  await page.getByRole("heading", { name: "Software updates" }).waitFor();
  await page.getByText("Installed version: v1.2.0").waitFor();
  await page.getByText("Update available").waitFor();
  await page.getByText("Illuc v1.3.0").waitFor();
  await page.getByText("A new stable release is available.").waitFor();
  await page.getByText("To update your self-hosted instance, run:").waitFor();
  await page.getByText("docker compose pull && docker compose up -d").waitFor();
  await inspectLayout(page, "updates-desktop-light");

  // Verify copy button hit target and clipboard write
  const copyButton = page.getByRole("button", { name: "Copy update command" });
  const box = await copyButton.boundingBox();
  assert(box && box.height >= 48, "Copy button must meet 48px touch target height");
  await copyButton.click();
  await page.getByRole("button", { name: "Copy update command" }).getByText("Copied").waitFor();
  const clipboardText = await page.evaluate(() => navigator.clipboard.readText());
  assert.equal(clipboardText, "docker compose pull && docker compose up -d");

  // 2. Desktop dark mode - available floating channel
  await page.getByRole("button", { name: "Account menu" }).click();
  await page.getByRole("button", { name: "Settings" }).click();
  await page.getByRole("tab", { name: "Appearance" }).click();
  await page.getByRole("button", { name: "Dark", exact: true }).click();
  await page.goBack();
  await page.getByRole("heading", { name: "Software updates" }).waitFor();
  await page.waitForFunction(() => document.documentElement.dataset.resolvedTheme === "dark");
  await inspectLayout(page, "updates-desktop-dark");

  // 3. Trip detail should not show update notice
  await page.getByRole("button", { name: /Autumn in Kyoto/i }).click();
  await page.getByRole("heading", { name: "Autumn in Kyoto" }).waitFor();
  assert.equal(await page.getByRole("heading", { name: "Software updates" }).count(), 0);

  // 4. Mobile 375px - pinned dark & light
  scenario = {
    updatesStatus: 200,
    updatesBody: {
      installedVersion: "1.2.0",
      latestVersion: "1.3.0",
      status: "available",
      channel: "1.2.0",
      pinned: true,
    },
  };
  await page.setViewportSize({ width: 375, height: 812 });
  await page.goto(baseUrl);
  await page.getByRole("heading", { name: "Software updates" }).waitFor();
  await page.getByText(/pinned image tag or digest/i).waitFor();
  const mobileCopyBox = await page
    .getByRole("button", { name: "Copy update command" })
    .boundingBox();
  assert(mobileCopyBox && mobileCopyBox.height >= 48, "Mobile copy button must be >= 48px tall");
  await inspectLayout(page, "updates-mobile-pinned-light");

  await page.getByRole("button", { name: "Account menu" }).click();
  await page.getByRole("button", { name: "Settings" }).click();
  await page.getByRole("tab", { name: "Appearance" }).click();
  await page.getByRole("button", { name: "Dark", exact: true }).click();
  await page.goBack();
  await page.getByRole("heading", { name: "Software updates" }).waitFor();
  await page.waitForFunction(() => document.documentElement.dataset.resolvedTheme === "dark");
  await inspectLayout(page, "updates-mobile-pinned-dark");

  // 5. Non-available (current) -> hidden
  scenario = {
    updatesStatus: 200,
    updatesBody: {
      installedVersion: "1.3.0",
      latestVersion: "1.3.0",
      status: "current",
      channel: "latest",
      pinned: false,
    },
  };
  await page.goto(baseUrl);
  await page.getByRole("heading", { name: "Autumn in Kyoto" }).waitFor();
  assert.equal(await page.getByRole("heading", { name: "Software updates" }).count(), 0);

  // 6. Server error (500) -> hidden with no alert banner
  scenario = {
    updatesStatus: 500,
    updatesBody: { code: "server_error", message: "Update check failed" },
  };
  await page.goto(baseUrl);
  await page.getByRole("heading", { name: "Autumn in Kyoto" }).waitFor();
  assert.equal(await page.getByRole("heading", { name: "Software updates" }).count(), 0);
  assert.equal(await page.getByRole("alert").count(), 0);

  assert.deepEqual(pageErrors, []);
  console.log("Playwright updates QA passed.");
} finally {
  await browser.close();
  server.close();
}
