// backup.tsx — BackupScreen: recovery phrase backup.
//
// Reveal is password-gated and shows the phrase, with the
// backed-up state and recovery profiles. The phrase is only ever
// shown from the unlocked vault in memory — it is never written
// to disk or the network by this screen. Backup shares were
// removed (owner order): the phrase is the recovery path, and
// the old /backup-shares route lands here.

import { useEffect, useState, type FormEvent } from 'react';
import { Link } from 'react-router';
import { useWakeLock } from './use-wake-lock';
import { useHideOnLeave } from '../ui/components/use-hide-on-leave';
import { useWallet } from '../state/wallet-context';
import {
  hasVault,
  vaultProfiles,
  verifyVaultPassword,
  withMnemonic,
} from '../wallet/vault';
import { readBackupDone, writeBackupDone } from '../wallet/backup-state';
import { isPassphraseUsed } from '../wallet/passphrase';
import { chainConfig, profileFor, SUPPORTED_CHAINS } from '../wallet/chains';
import { Badge } from '../ui/components/badge';
import { Button } from '../ui/components/button';
import {
  Card,
  CardContent,
  CardDescription,
  CardHeader,
} from '../ui/components/card';
import { RecoveryPhraseGrid } from '../ui/components/recovery-phrase-grid';
import { PasswordField } from '../ui/components/patterns';

// The reveal is password-gated when a password is set. With no
// password there is no password to check — the reveal asks for an
// explicit confirm instead, and says plainly that anyone with
// this device can see the words. The "Backed up" state is set
// when the phrase is revealed, and shows here and on Wallets.

// One row per DISTINCT derivation profile across all 95 supported
// chains — the same dedup the create and import flows use when they
// store the vault's profileIds. The sixty-six chains with an EVM
// chain id share chameleonkit-evm-bip44-v1, so they collapse to one "Ethereum" row; Solana,
// Litecoin and Dogecoin have their own profiles and get their own
// rows. The old four-chain list understated what the phrase
// recovers: a vault stores twenty-seven profiles, not four.
const BACKUP_PROFILES: readonly string[] = [
  ...new Set(SUPPORTED_CHAINS.map((chain) => profileFor(chain))),
];

// F3 (polish, I-07): every profile shows a human name — the display
// name of the first chain that uses it (Ethereum for the shared EVM
// profile, Cosmos Hub for chameleonkit-cosmos-bip44-v1, and so on). Derived from
// the chain table, not a hand-kept map, so a future profile can never
// fall back to a bare internal ID. The ID stays as small secondary text
// under the name: it is what a restore log shows, and the user writing
// the profile down writes the name.
function profileLabel(profileId: string): string {
  const chain = SUPPORTED_CHAINS.find(
    (candidate) => profileFor(candidate) === profileId,
  );
  return chain !== undefined ? chainConfig(chain).displayName : profileId;
}

// Round 2: the four backup reminders are one compact list, not four
// large cards repeating the same "not verified" note. The section intro
// already says these are reminders this app cannot verify.
const guidanceItems = [
  { id: 'paper', label: 'On paper' },
  { id: 'offline', label: 'Offline, two places' },
  { id: 'sharing', label: 'Never shared' },
  { id: 'photo', label: 'Never photographed' },
];

type RevealStage = 'idle' | 'password' | 'confirm' | 'revealed';

function RecoveryPhrasePanel({
  profiles,
  onBackedUp,
}: {
  profiles: string[];
  onBackedUp: () => void;
}) {
  // Screens mocked in tests may omit this; only an explicit false means
  // "no password" — a password vault is the safe default.
  const { vaultHasPassword = true } = useWallet();
  const [stage, setStage] = useState<RevealStage>('idle');
  const [password, setPassword] = useState('');
  const [passwordError, setPasswordError] = useState<string | null>(null);
  const [revealError, setRevealError] = useState<string | null>(null);
  const [isVerifying, setIsVerifying] = useState(false);
  const [words, setWords] = useState<string[] | null>(null);
  // F3 (polish, I-08): the stored note is said once, above the list —
  // not on all 27 rows. Rows only carry a note when they are NOT
  // stored, which is the case that needs flagging.
  const storedCount = BACKUP_PROFILES.filter((profileId) =>
    profiles.includes(profileId),
  ).length;

  // Iter69: keep the screen awake while the phrase is revealed
  // for copying.
  useWakeLock(stage === 'revealed');
  // Iter79: leaving ends the reveal - switch tab or app and
  // the phrase hides; showing it again asks the password
  // again, exactly as the first reveal did.
  useHideOnLeave(stage === 'revealed', () => {
    setWords(null);
    setStage('idle');
  });

  // The phrase lives in panel state only while revealed; clear it on unmount.
  useEffect(() => () => {
    setWords(null);
  }, []);

  function handleReveal() {
    // The mnemonic is available only while the vault is unlocked (or
    // was created in this session). A vault that is locked — or that
    // could not unlock, e.g. created before the stored key existed —
    // has a verifiable password but no mnemonic in the closure, so
    // withMnemonic throws; report that instead of crashing the click.
    try {
      setWords(withMnemonic((mnemonic) => mnemonic.split(' ')));
      setRevealError(null);
      setStage('revealed');
      onBackedUp();
    } catch (cause) {
      setRevealError(
        cause instanceof Error ? cause.message : String(cause),
      );
    }
  }

  async function handleVerifyPassword(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (isVerifying) return;
    setPasswordError(null);
    setRevealError(null);
    setIsVerifying(true);
    try {
      // The password is verified (trial decrypt, no state change) only
      // as a gate before the phrase may be shown. The BIP-39
      // passphrase is not asked for: it never leaves the session, no
      // vault API re-establishes it, and the phrase itself does not
      // depend on it.
      if (!(await verifyVaultPassword(password))) {
        setPasswordError('Incorrect password.');
        setPassword('');
        return;
      }
      setPassword('');
      // Password-only reveal (S3-A): no quiz stage. A correct
      // password shows the phrase straight away.
      handleReveal();
    } catch (cause) {
      setPasswordError(cause instanceof Error ? cause.message : String(cause));
      setPassword('');
    } finally {
      setIsVerifying(false);
    }
  }

  function handleHide() {
    setWords(null);
    setStage('idle');
  }

  // S1 (single-column stacked): intro, Reveal, Profiles and Guidance
  // stack full-width, one below another, at every width - no side by
  // side columns. The plain order-* classes govern the stack (intro,
  // reveal, profiles, guidance).
  return (
    <div className="flex flex-col space-y-4">
      {/* P3-A (style B): the phrase panel is flat — uniform radius,
          1px hairline borders. */}
      <Card className="order-1">
        <CardHeader>
          <CardDescription>
            {isPassphraseUsed()
              ? "Your words plus passphrase are the backup."
              : "Your recovery words are the only backup."}
          </CardDescription>
        </CardHeader>
        <CardContent className="space-y-3">
          <ol className="list-decimal space-y-1 pl-5 text-base leading-6">
            <li>Write them down, in order, on paper.</li>
            <li>
              Test recovery in a fresh browser profile, from{' '}
              <Link
                to="/import-wallet"
                className="font-medium underline underline-offset-4 py-3.5 -my-3.5"
              >
                Import wallet
              </Link>
              .
            </li>
          </ol>
          {isPassphraseUsed() && (
            <p className="text-base leading-6">
              Passphrase also required — words alone restore a different
              wallet. Keep both on paper.
            </p>
          )}
        </CardContent>
      </Card>

      {/* F3 (polish, I-10): at lg the Reveal column no longer sits
          beside the 27-row profiles list with a void under it. The
          grid is now intro (full width) / Reveal + Guidance side by
          side / Profiles full width below. Mobile order is unchanged
          (intro, Reveal, Profiles, Guidance) via the order-* classes;
          the lg:order-* classes place the desktop columns. */}
      <section aria-labelledby="backup-profiles" className="order-3 space-y-2">
        <h2 id="backup-profiles" className="font-semibold">
          Recovery profiles
        </h2>
          {/* Lane 5: the 27-row profile list used to sit between the
              intro and the Reveal section, pushing the reveal two
              screens down. The rows are internal derivation ids the
              user cannot act on without the words, so they collapse
              into a disclosure; the heading and the list stay in the
              DOM, unchanged. */}
          <details className="rounded-flat-lg border border-border bg-paper p-4">
            <summary className="cursor-pointer text-sm font-semibold text-ink min-h-11 py-3.5">
              Show profiles
            </summary>
            <p className="mt-2 text-base leading-6 text-ink">
              Back up the profile names with the words.
            </p>
            <p className="mt-2 text-sm leading-5 text-muted-foreground">
              {`${storedCount} of ${BACKUP_PROFILES.length} stored.`}
            </p>
            <ul className="mt-2 divide-y rounded-flat-sm border border-border bg-paper">
              {BACKUP_PROFILES.map((profileId) => {
                const stored = profiles.includes(profileId);
                return (
                  <li
                    key={profileId}
                    className="flex flex-wrap items-baseline justify-between gap-x-3 gap-y-0.5 px-3 py-2"
                  >
                    <span className="min-w-0">
                      <span className="block text-base font-semibold text-ink">
                        {profileLabel(profileId)}
                      </span>
                      <span className="block break-all text-sm leading-relaxed text-muted-foreground">
                        {profileId}
                      </span>
                    </span>
                    {!stored && (
                      <span className="text-sm leading-relaxed text-ink">
                        Not stored — different addresses on restore.
                      </span>
                    )}
                  </li>
                );
              })}
            </ul>
          </details>
        </section>

        <section aria-label="Backup guidance" className="order-4 space-y-2">
          <p className="text-base text-ink">
            Reminders, not proof — the app can&apos;t verify them.
          </p>
          {/* S3-A: one 4-line list (Lane D §3 #170 / §4). The long
              bulleted list said the same four facts as this compact
              list, so it is deleted — not shortened. No check mark:
              these are reminders, not completed steps. F3 (polish,
              I-09): the en-dash markers are gone too — they read as
              unchecked boxes on a list the app cannot verify. */}
          <ul className="divide-y rounded-flat-sm border border-border bg-paper">
            {guidanceItems.map((item) => (
              <li
                key={item.id}
                className="px-3 py-2 text-base text-ink"
              >
                {item.label}
              </li>
            ))}
          </ul>
          {/* T43 (d): the backup screen states what an xpub alone
              cannot do. An extended public key restores watch-only
              monitoring, never spending access — spending is restored
              from the recovery words. */}
          <p className="text-base text-ink">
            An extended public key alone cannot recover spending
            access — it only restores watch-only monitoring. Spending
            access is restored from the recovery words.
          </p>
        </section>

      <section aria-labelledby="reveal-heading" className="order-2 space-y-3">
        <h2 id="reveal-heading" className="font-semibold">
          Reveal
        </h2>
        {stage === 'idle' && (
          <>
            <p className="text-sm leading-5 text-muted-foreground">
              {vaultHasPassword
                ? "Anyone with these words can spend. Check nobody is watching, recording or screen-sharing before you reveal them."
                : "Anyone with these words can spend. No password gates this reveal. Check nobody is watching, recording or screen-sharing before you reveal them."}
            </p>
            <Button
              onClick={() =>
                setStage(vaultHasPassword ? 'password' : 'confirm')
              }
              flat
            >
              Reveal phrase
            </Button>
          </>
        )}

        {stage === 'confirm' && (
          <div className="space-y-4">
            <p className="text-base leading-6">
              Anyone with this device can see the words once shown.
            </p>
            <div className="flex flex-wrap gap-3">
              <Button onClick={handleReveal} flat>
                Show words
              </Button>
              <Button
                type="button"
                variant="secondary"
                onClick={() => setStage('idle')}
                flat
              >
                Cancel
              </Button>
            </div>
            {revealError && (
              <p role="alert" className="text-base text-destructive">
                {revealError}
              </p>
            )}
          </div>
        )}

        {stage === 'password' && (
          <form onSubmit={handleVerifyPassword} className="space-y-4">
            {/* Iter57: the shared PasswordField, so this password
                gets the same Show/Hide toggle as lock, create,
                import and security — it was a raw masked input. */}
            <PasswordField
              id="reveal-password"
              label="Password"
              autoComplete="current-password"
              value={password}
              onChange={(event) => { setPassword(event.target.value); setPasswordError(null); }}
              disabled={isVerifying}
              aria-invalid={passwordError !== null}
              aria-describedby={passwordError ? 'reveal-error' : undefined}
            />

            {passwordError && (
              <p
                id="reveal-error"
                role="alert"
                className="text-base text-destructive"
              >
                {passwordError}
              </p>
            )}

            {/* L-7: the confirm stage has a Cancel back to idle; the
                password stage had none — a user who tapped Reveal by
                mistake could only leave the screen. Cancelling clears
                the typed password and both errors. */}
            <div className="flex flex-wrap gap-3">
              <Button type="submit" disabled={isVerifying} flat>
                {isVerifying ? 'Verifying…' : 'Verify'}
              </Button>
              <Button
                type="button"
                variant="secondary"
                disabled={isVerifying}
                onClick={() => {
                  setPassword('');
                  setPasswordError(null);
                  setRevealError(null);
                  setStage('idle');
                }}
                flat
              >
                Cancel
              </Button>
            </div>
            {revealError && (
              <p role="alert" className="text-base text-destructive">
                {revealError}
              </p>
            )}
          </form>
        )}

        {stage === 'revealed' && words !== null && (
          <div className="space-y-4">
            <p className="text-sm leading-5 text-muted-foreground">
              Write in order, then hide.
            </p>
            {/* P3-A (style B): flat, numbered, mono tiles — the shared
                phrase grid. Iter21: print-hidden — a revealed phrase
                must not reach a printer spool or print-to-PDF file;
                the guidance is to write it by hand. */}
            <div data-print-hide>
              <RecoveryPhraseGrid words={words} />
            </div>
            <p className="chameleonkit-print-only text-base">
              Phrase hidden in print — write it by hand.
            </p>
            <div className="flex flex-wrap gap-3">
              <Button type="button" variant="secondary" onClick={handleHide} flat>
                Hide phrase
              </Button>
            </div>
            {/* DA-124: the warning belongs to the copy action itself —
                the clipboard holds all the words until it clears. */}
            <p className="text-sm text-muted-foreground">
              Write the words by hand. Clipboard managers and other apps can read copied text, so the phrase is not offered for copying.
            </p>
          </div>
        )}
      </section>
    </div>
  );
}

export function BackupScreen() {
  // The gate reads storage directly, like the old mnemonic screen:
  // the panel only exists with a vault.
  const [profiles] = useState<string[] | null>(() =>
    hasVault() ? vaultProfiles() : null,
  );
  const [backedUp, setBackedUp] = useState<boolean>(() => readBackupDone());

  function markBackedUp(): void {
    writeBackupDone();
    setBackedUp(true);
  }

  if (profiles === null) {
    return (
      <div className="space-y-4">
        <h1 className="text-2xl font-bold leading-8 text-ink">Recovery phrase</h1>
        <p className="text-base leading-6">Nothing to back up yet.</p>
        <Button asChild size="lg">
          <Link to="/create-wallet">Create wallet</Link>
        </Button>
      </div>
    );
  }

  return (
    <div id="backup-panel" className="space-y-4">
      <div className="flex flex-wrap items-center gap-2">
        <h1 className="text-2xl font-bold leading-8 text-ink">Recovery phrase</h1>
        {backedUp && (
          <Badge variant="success">Backup step done</Badge>
        )}
      </div>
      <RecoveryPhrasePanel profiles={profiles} onBackedUp={markBackedUp} />
      <Link to="/" className="inline-flex min-h-11 items-center text-sm underline underline-offset-4">
        Back
      </Link>
    </div>
  );
}
