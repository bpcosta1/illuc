import { execFileSync } from "node:child_process";
import { readFile } from "node:fs/promises";
import { dirname, resolve } from "node:path";
import { fileURLToPath } from "node:url";

const scriptDir = dirname(fileURLToPath(import.meta.url));
const webDir = resolve(scriptDir, "..");
const specPath = resolve(webDir, "../backend/openapi.yaml");
const generatedPath = resolve(webDir, "src/api/generated.ts");
const cliPath = resolve(webDir, "node_modules/.bin/openapi-typescript");

let expected: string;
try {
  expected = execFileSync(cliPath, [specPath], {
    cwd: webDir,
    encoding: "utf8",
    maxBuffer: 10 * 1024 * 1024,
  });
} catch (error) {
  console.error("Failed to generate OpenAPI types:", error);
  process.exit(1);
}

let actual: string;
try {
  actual = await readFile(generatedPath, "utf8");
} catch {
  console.error("Missing src/api/generated.ts. Run `bun run api:generate`.");
  process.exit(1);
}

if (actual !== expected) {
  console.error(
    "OpenAPI types in src/api/generated.ts are out of sync with ../backend/openapi.yaml.",
  );
  console.error("Run `bun run api:generate` inside web/ to regenerate them.");
  process.exit(1);
}

console.log("OpenAPI types are in sync with ../backend/openapi.yaml.");
