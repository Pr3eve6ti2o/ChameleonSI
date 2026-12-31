// @vitest-environment jsdom
// Merchant-only auto-sweep settings: off by default, addresses only,
// validation from wallet/autosweep. Never on the payer page.
import { describe, expect, it, beforeEach } from "vitest";
import { createRoot } from "react-dom/client";
import { act } from "react-dom/test-utils";
import { AutosweepSettingsSection } from "./autosweep-settings";

const testGlobal = globalThis as typeof globalThis & {
  IS_REACT_ACT_ENVIRONMENT?: boolean;
};
testGlobal.IS_REACT_ACT_ENVIRONMENT = true;

const DEST = "0x1111111111111111111111111111111111111111";
const FACTORY = "0x2222222222222222222222222222222222222222";
const RELAYER = "0x3333333333333333333333333333333333333333";

function render() {
  const container = document.createElement("div");
  document.body.appendChild(container);
  const root = createRoot(container);
  act(() => {
    root.render(<AutosweepSettingsSection />);
  });
  return container;
}

function setInput(container: HTMLElement, id: string, value: string) {
  const input = container.querySelector<HTMLInputElement>(`#${id}`);
  if (!input) throw new Error(`missing #${id}`);
  act(() => {
    const setter = Object.getOwnPropertyDescriptor(
      window.HTMLInputElement.prototype,
      "value",
    )?.set;
    setter?.call(input, value);
    input.dispatchEvent(new Event("input", { bubbles: true }));
  });
}

describe("AutosweepSettingsSection", () => {
  beforeEach(() => {
    window.localStorage.clear();
    document.body.innerHTML = "";
  });

  it("is off by default with no address fields shown", () => {
    const container = render();
    expect(container.textContent).toContain("Auto-sweep");
    expect(container.textContent).toContain("Off.");
    expect(container.querySelector("#autosweep-destination")).toBeNull();
    const toggle = container.querySelector('[role="switch"]');
    expect(toggle?.getAttribute("aria-checked")).toBe("false");
  });

  it("arrow button closes and reopens the section", () => {
    const container = render();
    const arrow = container.querySelector<HTMLButtonElement>(
      'button[aria-expanded][aria-label="Auto-sweep"]',
    );
    expect(arrow).not.toBeNull();
    expect(arrow?.getAttribute("aria-expanded")).toBe("true");
    expect(container.querySelector('[role="switch"]')).not.toBeNull();
    act(() => arrow?.click());
    expect(arrow?.getAttribute("aria-expanded")).toBe("false");
    expect(container.querySelector('[role="switch"]')).toBeNull();
    expect(container.textContent).toContain("Auto-sweep");
    act(() => arrow?.click());
    expect(arrow?.getAttribute("aria-expanded")).toBe("true");
    expect(container.querySelector('[role="switch"]')).not.toBeNull();
  });

  it("enabling shows collection, factory and gas wallet fields", () => {
    const container = render();
    const toggle = container.querySelector<HTMLButtonElement>('[role="switch"]');
    act(() => toggle?.click());
    expect(container.textContent).toContain(
      "6 EVM testnets + Tron Nile (optional)",
    );
    expect(container.textContent).not.toContain("All networks");
    expect(container.querySelector("#autosweep-chain")).toBeNull();
    expect(container.querySelector("select")).toBeNull();
    expect(container.querySelector("#autosweep-destination")).not.toBeNull();
    expect(container.querySelector("#autosweep-factory")).not.toBeNull();
    expect(container.querySelector("#autosweep-relayer")).not.toBeNull();
    expect(container.querySelector("#autosweep-relayer-url")).not.toBeNull();
    // No manual sweep button, and nothing here sweeps: this section
    // only records settings on the device. A browser button could
    // not reach an arbitrary relayer origin under the pinned CSP
    // anyway; the relayer server is configured separately.
    expect(container.textContent).not.toContain("Sweep now");
    expect(container.textContent).toContain("Relayer URL (record only)");
  });

  it("valid testnet config saves addresses only", () => {
    const container = render();
    act(() =>
      container.querySelector<HTMLButtonElement>('[role="switch"]')?.click(),
    );
    setInput(container, "autosweep-destination", DEST);
    setInput(container, "autosweep-factory", FACTORY);
    setInput(container, "autosweep-relayer", RELAYER);
    const save = Array.from(container.querySelectorAll("button")).find(
      (b) => b.textContent === "Save",
    );
    expect(save?.disabled).toBe(false);
    act(() => save?.click());
    expect(container.textContent).toContain("Saved.");
    const stored = window.localStorage.getItem("chameleonkit-autosweep-config") ?? "";
    expect(stored).toContain(DEST);
    const parsed = JSON.parse(stored) as { chainIds?: number[] };
    expect(parsed.chainIds).toEqual([11155111, 84532, 421614, 11155420, 80002, 97]);
    expect(stored.toLowerCase()).not.toContain("seed");
    expect(stored.toLowerCase()).not.toContain("private");
  });

  it("relayer equal to destination is refused", () => {
    const container = render();
    act(() =>
      container.querySelector<HTMLButtonElement>('[role="switch"]')?.click(),
    );
    setInput(container, "autosweep-destination", DEST);
    setInput(container, "autosweep-factory", FACTORY);
    setInput(container, "autosweep-relayer", DEST);
    expect(container.textContent).toContain("relayer must differ");
    const save = Array.from(container.querySelectorAll("button")).find(
      (b) => b.textContent === "Save",
    );
    expect(save?.disabled).toBe(true);
  });

  function fillValid(container: HTMLElement) {
    act(() =>
      container.querySelector<HTMLButtonElement>('[role="switch"]')?.click(),
    );
    setInput(container, "autosweep-destination", ` ${DEST} `);
    setInput(container, "autosweep-factory", FACTORY);
    setInput(container, "autosweep-relayer", RELAYER);
  }

  function saveButton(container: HTMLElement) {
    return Array.from(container.querySelectorAll("button")).find(
      (b) => b.textContent === "Save",
    );
  }

  it("trims addresses on save and reads record-only, never Automatic", () => {
    const container = render();
    fillValid(container);
    expect(container.textContent).toContain("Not saved.");
    expect(container.textContent).not.toContain("Automatic.");
    act(() => saveButton(container)?.click());
    const stored = JSON.parse(
      window.localStorage.getItem("chameleonkit-autosweep-config") ?? "{}",
    ) as { destination?: string };
    expect(stored.destination).toBe(DEST);
    // Saved config does not itself sweep: the status must say the
    // relayer server still has to be configured separately.
    expect(container.textContent).toContain(
      "Saved on this device. Configure the relayer server separately to sweep.",
    );
    expect(container.textContent).not.toContain("Automatic.");
  });

  it("bad EIP-55 checksum blocks saving; correct checksum passes", () => {
    const container = render();
    act(() =>
      container.querySelector<HTMLButtonElement>('[role="switch"]')?.click(),
    );
    // Known checksummed address with one letter's case flipped.
    setInput(
      container,
      "autosweep-destination",
      "0xd8da6BF26964aF9D7eEd9e03E53415D37aA96045",
    );
    setInput(container, "autosweep-factory", FACTORY);
    setInput(container, "autosweep-relayer", RELAYER);
    expect(container.textContent).toContain("EIP-55 checksum");
    expect(saveButton(container)?.disabled).toBe(true);
    setInput(
      container,
      "autosweep-destination",
      "0xd8dA6BF26964aF9D7eEd9e03E53415D37aA96045",
    );
    expect(container.textContent).not.toContain("EIP-55 checksum");
    expect(saveButton(container)?.disabled).toBe(false);
  });

  it("turning off can be saved and persists", () => {
    const container = render();
    fillValid(container);
    act(() => saveButton(container)?.click());
    act(() =>
      container.querySelector<HTMLButtonElement>('[role="switch"]')?.click(),
    );
    expect(saveButton(container)?.disabled).toBe(false);
    act(() => saveButton(container)?.click());
    const stored = JSON.parse(
      window.localStorage.getItem("chameleonkit-autosweep-config") ?? "{}",
    ) as { enabled?: boolean };
    expect(stored.enabled).toBe(false);
    expect(container.textContent).toContain("Off.");
  });

  it("Tron fields are optional, but partial Tron config blocks saving", () => {
    const container = render();
    fillValid(container);
    expect(container.querySelector("#autosweep-tron-destination")).not.toBeNull();
    expect(saveButton(container)?.disabled).toBe(false);
    setInput(
      container,
      "autosweep-tron-destination",
      "TR7NHqjeKQxGTCi8q8ZY4pL8otSzgjLj6t",
    );
    expect(saveButton(container)?.disabled).toBe(true);
    expect(container.textContent).toContain("Tron address");
  });

  it("non-http relayer URL blocks saving", () => {
    const container = render();
    fillValid(container);
    setInput(container, "autosweep-relayer-url", "javascript:alert(1)");
    expect(container.textContent).toContain("http(s)");
    expect(saveButton(container)?.disabled).toBe(true);
  });

  it("plain http to a remote host warns but does not block saving", () => {
    const container = render();
    fillValid(container);
    setInput(container, "autosweep-relayer-url", "http://example.com:8787");
    expect(container.textContent).toContain("unencrypted");
    expect(saveButton(container)?.disabled).toBe(false);
    setInput(container, "autosweep-relayer-url", "http://localhost:8787");
    expect(container.textContent).not.toContain("unencrypted");
  });
});
