#!/usr/bin/env node
// A-SC34: fail when a tracked file over 5 MiB is not allow-listed, so
// new large binaries need a deliberate reviewed exception. Existing
// large files are listed by the check itself on first run; keep the
// allow-list explicit and shrink it when a binary is removed.
import { execFileSync } from "node:child_process";
import { statSync } from "node:fs";

const LIMIT = 5 * 1024 * 1024;
const ALLOW = new Set([
  // Android wallet-core AAR (vendored engine; see THIRD-PARTY-NOTICES)
  "apps/android/app/libs/wallet-core-4.11.2.aar",
  // Test-only debug APK kept in tree (owner release-signing decision pending)
  "apps/android/ChameleonSI-0.10.88.apk",
]);

const files = execFileSync("git", ["ls-files"], { encoding: "utf8" })
  .split("\n")
  .filter(Boolean);
const offenders = [];
let checked = 0;
for (const file of files) {
  let size;
  try {
    size = statSync(file).size;
  } catch {
    continue;
  }
  checked += 1;
  if (size > LIMIT && !ALLOW.has(file)) offenders.push(`${file} (${size} bytes)`);
}
if (offenders.length > 0) {
  console.error(`large tracked files over ${LIMIT} bytes not allow-listed:`);
  for (const line of offenders) console.error(`  ${line}`);
  process.exit(1);
}
console.log(`check-large-files: ${checked} tracked files, none over limit unlisted`);
