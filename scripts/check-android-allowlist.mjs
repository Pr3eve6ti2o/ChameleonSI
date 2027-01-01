// check-android-allowlist.mjs — B73: the Android app's
// permission surface and dependency groups are an allow-list.
// A new permission or a new dependency group fails this check
// until a builder adds it here with a reason, so the surface
// grows by decision, not by drift. Wave 3 extends the same
// discipline to the exported-component surface and the
// manifest hardening attributes the MASVS mapping claims
// (backup off, cleartext off, extraction rules and network
// security config wired, never debuggable): a manifest edit
// that widens any of them fails here, not in a later audit.
// See docs/ANDROID-MASVS-MAPPING.md.
import { readFileSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';

const root = join(dirname(fileURLToPath(import.meta.url)), '..');
const failures = [];

// Permission -> why the wallet needs it.
const ALLOWED_PERMISSIONS = new Map([
  ['android.permission.INTERNET', 'chain data and price requests'],
  [
    'android.permission.ACCESS_NETWORK_STATE',
    'connectivity-loss callback for the last-known-prices banner (0.10.84)',
  ],
  ['android.permission.VIBRATE', 'haptic confirmation feedback'],
  ['android.permission.CAMERA', 'QR scanning for addresses/requests'],
  ['android.permission.POST_NOTIFICATIONS', 'payment-settled notices'],
  [
    'android.permission.DETECT_SCREEN_CAPTURE',
    'warn when a sensitive screen is captured',
  ],
  [
    'android.permission.HIDE_OVERLAY_WINDOWS',
    'hide overlay windows over sensitive screens (tapjacking defence)',
  ],
  [
    'android.permission.USE_BIOMETRIC',
    'biometric unlock prompt bound to the vault keystore key',
  ],
]);

const manifest = readFileSync(
  join(root, 'apps/android/app/src/main/AndroidManifest.xml'),
  'utf8',
);
const permissions = [
  ...manifest.matchAll(/uses-permission[^>]*android:name="([^"]+)"/g),
].map((match) => match[1]);
for (const permission of permissions) {
  if (!ALLOWED_PERMISSIONS.has(permission)) {
    failures.push(`permission not on the allow-list: ${permission}`);
  }
}

// Dependency groups allowed in the version catalogue. A new
// group means a new supplier in the signing app: review it,
// then extend this list in the same change.
const ALLOWED_GROUPS = [
  'androidx.',
  'com.google.',
  'com.squareup.',
  'io.coil-kt',
  'org.jetbrains',
  'org.bouncycastle',
  'com.journeyapps',
  'io.github.g0dkar',
  'junit',
  'org.robolectric',
  'org.json',
  'com.google.protobuf',
  'wallet.core',
];
const catalogue = readFileSync(
  join(root, 'apps/android/gradle/libs.versions.toml'),
  'utf8',
);
const modules = [
  ...catalogue.matchAll(/group\s*=\s*"([^"]+)"/g),
].map((match) => match[1]);
for (const moduleName of modules) {
  if (!ALLOWED_GROUPS.some((prefix) => moduleName.startsWith(prefix))) {
    failures.push(`dependency group not on the allow-list: ${moduleName}`);
  }
}

// Exported components: the main activity, its launcher
// aliases and the DUMP-gated profile receiver are the
// whole exported surface. Anything else exported — or
// the FileProvider losing its not-exported attribute —
// fails until it is added here with a reason.
const ALLOWED_EXPORTED = new Map([
  ['.MainActivity', 'the wallet activity'],
  ['.MainActivityDefault', 'launcher alias (default icon)'],
  ['.MainActivityViolet', 'launcher alias (violet icon)'],
  ['.MainActivityMidnight', 'launcher alias (midnight icon)'],
  [
    'androidx.profileinstaller.ProfileInstallReceiver',
    'baseline-profile install, DUMP-permission gated',
  ],
]);
const components = [
  ...manifest.matchAll(
    /<(activity|activity-alias|receiver|service|provider)\b[^>]*>/gs,
  ),
].map((match) => match[0]);
let exportedCount = 0;
for (const component of components) {
  const name = component.match(/android:name="([^"]+)"/)?.[1] ?? '(unnamed)';
  const exported = component.match(/android:exported="([^"]+)"/)?.[1];
  if (exported === undefined) {
    failures.push(`component ${name} declares no android:exported`);
  } else if (exported === 'true') {
    exportedCount += 1;
    if (!ALLOWED_EXPORTED.has(name)) {
      failures.push(`exported component not on the allow-list: ${name}`);
    }
    if (
      name === 'androidx.profileinstaller.ProfileInstallReceiver' &&
      !component.includes('android:permission="android.permission.DUMP"')
    ) {
      failures.push('profile receiver exported without the DUMP gate');
    }
  }
}
for (const name of ALLOWED_EXPORTED.keys()) {
  if (!components.some((component) => component.includes(`android:name="${name}"`))) {
    failures.push(`allow-listed exported component missing: ${name}`);
  }
}

// Manifest hardening the MASVS mapping claims. Each
// attribute must be present with exactly this value;
// debuggable must never be declared true (release builds
// are not debuggable, and the manifest must not say
// otherwise for any variant).
const REQUIRED_ATTRIBUTES = new Map([
  ['android:allowBackup="false"', 'vault never enters cloud backup'],
  ['android:fullBackupContent="false"', 'no full-backup content'],
  [
    'android:dataExtractionRules="@xml/data_extraction_rules"',
    'device-transfer extraction rules wired',
  ],
  ['android:usesCleartextTraffic="false"', 'no cleartext traffic'],
  [
    'android:networkSecurityConfig="@xml/network_security_config"',
    'network security config wired',
  ],
]);
for (const [attribute, why] of REQUIRED_ATTRIBUTES) {
  if (!manifest.includes(attribute)) {
    failures.push(`manifest hardening missing: ${attribute} (${why})`);
  }
}
if (manifest.includes('android:debuggable="true"')) {
  failures.push('manifest declares android:debuggable="true"');
}

if (failures.length > 0) {
  console.error(`check-android-allowlist: ${failures.length} failure(s)`);
  for (const failure of failures) console.error(`- ${failure}`);
  process.exit(1);
}
console.log(
  `check-android-allowlist: ${permissions.length} permissions, ` +
    `${modules.length} catalogue modules, ${exportedCount} exported ` +
    'components, manifest hardening present, all allow-listed',
);
