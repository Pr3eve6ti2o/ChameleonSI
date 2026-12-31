import type { ComponentProps, ReactNode } from "react";

import { ChameleonkitLoading } from "./loading";

/** In-place loading pattern — renders a compact pulsing bar (UX-major Lane 7 merge, 2026-11-26):
    the full ChameleonkitLoading spinner (~99 px) overflowed every fixed-height
    box this component is placed in, so the spinner lives in ChameleonkitLoading
    only — never inside a Skeleton.
    P0-6 (one error pattern everywhere): the bar alone is wordless —
    the Transactions screen loaded for 10–35 s behind a bare dashed
    box with no text. Pass `label` and the box renders the compact
    ChameleonkitLoading row instead (24 px spinner + dots + the label beside
    it, ~24 px tall, so it fits the h-20/h-24 boxes the old spinner
    spilled out of) — skeleton + one line of text, as the pattern
    requires. Without a label the wordless pulsing bar is unchanged
    (asset rows, dashboard hero).
    P3-B (style B): the box itself is flat — uniform 12px radius,
    1px solid ink border. The old shape was a hand-drawn dashed
    wobbly outline (inline SVG path), which made loading read as
    "not built yet" (Lane F §1.10). */
export function Skeleton({
  className,
  label,
  children,
  ...props
}: ComponentProps<"div"> & { label?: string; children?: ReactNode }) {
  return (
    <div
      {...props}
      data-slot="skeleton"
      className={className}
      style={{
        position: "relative",
        display: "grid",
        placeItems: "center",
        padding: "1rem",
        backgroundColor: "var(--chameleonkit-paper)",
        color: "var(--chameleonkit-ink)",
        border: "1px solid var(--chameleonkit-ink)",
        borderRadius: "12px",
        ...props.style,
      }}
    >
      {label === undefined ? (
        <div
          role="status"
          aria-label="Loading…"
          style={{
            width: "60%",
            height: "12px",
            borderRadius: "999px",
            backgroundColor: "var(--chameleonkit-ink)",
            opacity: 0.18,
            animation: "chameleonkit-skeleton-pulse 1.4s ease-in-out infinite",
          }}
        >
          <span className="sr-only">Loading…</span>
        </div>
      ) : (
        <ChameleonkitLoading compact label={label} />
      )}
      {/* Children render inside the box, under the label — the Activity
          counter lives here, so the wait and its progress are one card
          instead of a card with a detached line below it. */}
      {children}
      {/* DA-136: the pulse keyframes live in globals.css now — this
          used to inject a <style> per mounted Skeleton. */}
    </div>
  );
}
