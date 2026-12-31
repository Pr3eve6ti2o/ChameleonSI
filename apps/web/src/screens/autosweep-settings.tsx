import { useEffect, useState } from "react";
import { Button } from "../ui/components/button";
import { Input } from "../ui/components/input";
import { Label } from "../ui/components/label";
import { SettingsSection, StatusLine } from "../ui/components/patterns";
import {
  AUTOSWEEP_TESTNET_CHAIN_IDS,
  validateAutosweepConfig,
  validateTronAutosweepConfig,
} from "../wallet/autosweep";

// Merchant-only auto-sweep settings. This section lives in Settings,
// never on the payer page: the payer sees Pay only. Addresses only —
// no seed, vault key or main-wallet private key is accepted here; the
// collection destination is fixed in each forwarder contract and the
// relayer holds gas only. Record-only: saving here stores the
// configuration on this device and nothing else — it does not contact
// a relayer, deploy anything or sweep. The relayer server must be
// configured with the same addresses separately before anything
// sweeps. See docs/AUTO-SWEEP.md.
const STORAGE_KEY = "chameleonkit-autosweep-config";

// One configuration covers every supported testnet at once — six EVM
// testnets, plus Tron Nile when its optional fields are filled. The
// same collection/gas addresses work on each EVM testnet, and the
// factory is deployed at the same address per network. No
// per-network selection, and no mainnet: contracts are unaudited.
export const AUTOSWEEP_ALL_NETWORKS = AUTOSWEEP_TESTNET_CHAIN_IDS;

interface StoredConfig {
  enabled: boolean;
  /** Every supported network; stored explicitly so the scope is clear. */
  chainIds: readonly number[];
  destination: string;
  factory: string;
  relayer: string;
  /** Optional Tron (Nile) addresses; all empty means Tron is off. */
  tronDestination: string;
  tronFactory: string;
  tronRelayer: string;
  /** Merchant's relayer service URL, recorded for reference only:
      this wallet never calls it, and saving it configures nothing
      on the server. */
  relayerUrl: string;
}

const EMPTY: StoredConfig = {
  enabled: false,
  chainIds: AUTOSWEEP_ALL_NETWORKS,
  destination: "",
  factory: "",
  relayer: "",
  tronDestination: "",
  tronFactory: "",
  tronRelayer: "",
  relayerUrl: "",
};

function readStored(): StoredConfig {
  try {
    const raw = window.localStorage.getItem(STORAGE_KEY);
    if (!raw) return EMPTY;
    const parsed = JSON.parse(raw) as Partial<StoredConfig>;
    return {
      enabled: parsed.enabled === true,
      // Older saves named one chainId; they now cover all networks.
      chainIds: AUTOSWEEP_ALL_NETWORKS,
      destination:
        typeof parsed.destination === "string" ? parsed.destination : "",
      factory: typeof parsed.factory === "string" ? parsed.factory : "",
      relayer: typeof parsed.relayer === "string" ? parsed.relayer : "",
      tronDestination:
        typeof parsed.tronDestination === "string"
          ? parsed.tronDestination
          : "",
      tronFactory:
        typeof parsed.tronFactory === "string" ? parsed.tronFactory : "",
      tronRelayer:
        typeof parsed.tronRelayer === "string" ? parsed.tronRelayer : "",
      relayerUrl:
        typeof parsed.relayerUrl === "string" ? parsed.relayerUrl : "",
    };
  } catch {
    return EMPTY;
  }
}

function isValidRelayerUrl(value: string): boolean {
  const trimmed = value.trim();
  if (trimmed === "") return true;
  try {
    const url = new URL(trimmed);
    return url.protocol === "https:" || url.protocol === "http:";
  } catch {
    return false;
  }
}

// Plain http to a non-local host would send the relayer API key
// unencrypted to anyone on the path. Localhost/private-network http
// stays allowed, so this warns rather than blocks.
function isPlainHttpRemote(value: string): boolean {
  try {
    const url = new URL(value.trim());
    if (url.protocol !== "http:") return false;
    const host = url.hostname;
    if (["localhost", "127.0.0.1", "[::1]"].includes(host)) return false;
    if (host.endsWith(".local")) return false;
    const octets = host.split(".").map(Number);
    if (octets.length === 4 && octets.every((n) => Number.isInteger(n))) {
      const [a, b] = octets as [number, number, number, number];
      if (a === 10 || (a === 172 && b >= 16 && b <= 31) || (a === 192 && b === 168)) {
        return false;
      }
    }
    return true;
  } catch {
    return false;
  }
}

export function AutosweepSettingsSection() {
  const [config, setConfig] = useState<StoredConfig>(EMPTY);
  const [saved, setSaved] = useState(false);
  const [dirty, setDirty] = useState(false);

  useEffect(() => {
    setConfig(readStored());
    setDirty(false);
  }, []);

  // Valid only when the same configuration passes on every network.
  const validations = AUTOSWEEP_ALL_NETWORKS.map((chainId) =>
    validateAutosweepConfig({
      chainId,
      destination: config.destination.trim(),
      factory: config.factory.trim(),
      relayer: config.relayer.trim(),
    }),
  );
  const validation =
    validations.find((result) => !result.ok) ?? validations[0]!;
  // Tron is optional: all three fields empty means Tron is off; any
  // one filled means all three must form a valid Nile configuration.
  const tronTouched = Boolean(
    config.tronDestination.trim()
    || config.tronFactory.trim()
    || config.tronRelayer.trim(),
  );
  const tronValidation = tronTouched
    ? validateTronAutosweepConfig({
      network: "nile",
      destination: config.tronDestination.trim(),
      factory: config.tronFactory.trim(),
      relayer: config.tronRelayer.trim(),
    })
    : { ok: true as const };
  const urlValid = isValidRelayerUrl(config.relayerUrl);
  const plainHttpRemote = isPlainHttpRemote(config.relayerUrl);
  // Recorded only for the configuration actually stored: unsaved
  // edits must not read as saved, and saved must not read as live —
  // the relayer server is configured separately.
  const ready = config.enabled && validation.ok && tronValidation.ok && urlValid && !dirty;
  // Saving the off state is always allowed, even with incomplete
  // addresses — otherwise turning the switch off could never persist.
  const canSave = !config.enabled || (validation.ok && tronValidation.ok && urlValid);

  function update(patch: Partial<StoredConfig>) {
    setSaved(false);
    setDirty(true);
    setConfig((current) => ({ ...current, ...patch }));
  }

  function save() {
    const normalized: StoredConfig = {
      ...config,
      destination: config.destination.trim(),
      factory: config.factory.trim(),
      relayer: config.relayer.trim(),
      tronDestination: config.tronDestination.trim(),
      tronFactory: config.tronFactory.trim(),
      tronRelayer: config.tronRelayer.trim(),
      relayerUrl: config.relayerUrl.trim(),
    };
    window.localStorage.setItem(STORAGE_KEY, JSON.stringify(normalized));
    setConfig(normalized);
    setSaved(true);
    setDirty(false);
  }

  return (
    <div id="settings-autosweep">
      <SettingsSection title="Auto-sweep" collapsible>
        <div className="space-y-4 py-2">
          <div className="flex min-h-11 items-center justify-between gap-4">
            <span className="text-base font-medium leading-6 text-ink">
              Record auto-sweep settings
            </span>
            <button
              type="button"
              role="switch"
              aria-checked={config.enabled}
              aria-label="Record auto-sweep settings"
              onClick={() => update({ enabled: !config.enabled })}
              className={`relative h-8 w-14 shrink-0 rounded-full transition-colors ${
                config.enabled ? "bg-sun" : "bg-paper"
              }`}
            >
              <span
                aria-hidden="true"
                className={`absolute top-1 size-6 rounded-full bg-ink transition-all ${
                  config.enabled ? "left-7" : "left-1"
                }`}
              />
            </button>
          </div>

          {config.enabled && (
            <div className="max-w-xl space-y-4">
              <div className="flex min-h-11 flex-wrap items-center justify-between gap-4">
                <span className="text-base font-medium leading-6 text-ink">
                  Networks
                </span>
                <span className="rounded-full bg-sun px-3 py-1 text-sm font-medium leading-5 text-ink">
                  6 EVM testnets + Tron Nile (optional)
                </span>
              </div>
              <div className="space-y-2">
                <Label htmlFor="autosweep-destination">
                  Collection wallet
                </Label>
                <Input
                  id="autosweep-destination"
                  type="text"
                  autoComplete="off"
                  spellCheck={false}
                  placeholder="0x…"
                  value={config.destination}
                  onChange={(event) =>
                    update({ destination: event.target.value })
                  }
                />
              </div>
              <div className="space-y-2">
                <Label htmlFor="autosweep-factory">Forwarder factory</Label>
                <Input
                  id="autosweep-factory"
                  type="text"
                  autoComplete="off"
                  spellCheck={false}
                  placeholder="0x…"
                  value={config.factory}
                  onChange={(event) => update({ factory: event.target.value })}
                />
              </div>
              <div className="space-y-2">
                <Label htmlFor="autosweep-relayer">Gas wallet</Label>
                <Input
                  id="autosweep-relayer"
                  type="text"
                  autoComplete="off"
                  spellCheck={false}
                  placeholder="0x…"
                  value={config.relayer}
                  onChange={(event) => update({ relayer: event.target.value })}
                />
              </div>
              <div className="space-y-2">
                <Label htmlFor="autosweep-tron-destination">
                  Tron collection wallet (optional)
                </Label>
                <Input
                  id="autosweep-tron-destination"
                  type="text"
                  autoComplete="off"
                  spellCheck={false}
                  placeholder="T…"
                  value={config.tronDestination}
                  onChange={(event) =>
                    update({ tronDestination: event.target.value })
                  }
                />
              </div>
              <div className="space-y-2">
                <Label htmlFor="autosweep-tron-factory">
                  Tron forwarder factory
                </Label>
                <Input
                  id="autosweep-tron-factory"
                  type="text"
                  autoComplete="off"
                  spellCheck={false}
                  placeholder="T…"
                  value={config.tronFactory}
                  onChange={(event) =>
                    update({ tronFactory: event.target.value })
                  }
                />
              </div>
              <div className="space-y-2">
                <Label htmlFor="autosweep-tron-relayer">Tron gas wallet</Label>
                <Input
                  id="autosweep-tron-relayer"
                  type="text"
                  autoComplete="off"
                  spellCheck={false}
                  placeholder="T…"
                  value={config.tronRelayer}
                  onChange={(event) =>
                    update({ tronRelayer: event.target.value })
                  }
                />
              </div>
              <div className="space-y-2">
                <Label htmlFor="autosweep-relayer-url">
                  Relayer URL (record only)
                </Label>
                <Input
                  id="autosweep-relayer-url"
                  type="url"
                  autoComplete="off"
                  spellCheck={false}
                  placeholder="https://…"
                  value={config.relayerUrl}
                  onChange={(event) =>
                    update({ relayerUrl: event.target.value })
                  }
                />
              </div>
              {!validation.ok &&
                (config.destination || config.factory || config.relayer) && (
                  <StatusLine tone="danger">{validation.reason}</StatusLine>
                )}
              {!tronValidation.ok && (
                <StatusLine tone="danger">{tronValidation.reason}</StatusLine>
              )}
              {!urlValid && (
                <StatusLine tone="danger">
                  Relayer URL must be an http(s) URL.
                </StatusLine>
              )}
              {urlValid && plainHttpRemote && (
                <StatusLine tone="warning">
                  Plain http would send the relayer API key unencrypted.
                  Use https, or keep the relayer on a private network.
                </StatusLine>
              )}
            </div>
          )}

          {saved && <StatusLine tone="success">Saved.</StatusLine>}
          {(config.enabled || dirty) && (
            <Button type="button" flat disabled={!canSave} onClick={save}>
              Save
            </Button>
          )}

          <div className="flex min-h-11 flex-wrap items-center justify-between gap-4">
            <span className="text-sm leading-5 text-muted-foreground">
              {ready
                ? "Saved on this device. Configure the relayer server separately to sweep."
                : dirty
                  ? "Not saved."
                  : config.enabled
                    ? "Not set up."
                    : "Off."}
            </span>
          </div>
        </div>
      </SettingsSection>
    </div>
  );
}
