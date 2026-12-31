#!/usr/bin/env python3
"""Secret scan for the wallet repo — written for B12 as the anti-DA-001.

DA-001 in the chameleonsi audit was a CI "secret scan" whose script had no CLI
entry point: it scanned nothing and exited 0 (false green). This scanner
is the opposite on purpose:

* it has a real entry point and WALKS the tree itself,
* it prints how many files it scanned (zero coverage is visible),
* `--self-test` plants a fake secret in a temp tree and proves the
  scanner catches it before trusting a clean result,
* findings exit non-zero,
* files it cannot scan (known binary extensions, undecodable or
  unreadable files) are reported as warnings with a count, never
  silently skipped. Warnings do not change the exit code: known
  binaries (APK/AAR/keystore) are expected in this tree, so failing
  on them would keep CI permanently red and train everyone to ignore
  the gate — but the skipped coverage stays visible in the output,
  which is the DA-001 lesson. A warning for a file that should be
  text is a prompt to rename, convert or explicitly review it.

Usage:
    python3 scripts/secret_scan.py [root]        # scan (default: repo root)
    python3 scripts/secret_scan.py --self-test   # prove the scanner works

Allowlist: scripts/secret-scan-allowlist.txt, one entry per line:
    <relative/path> :: <substring of the matched line> :: <reason>
The standard BIP-39 test mnemonic ("abandon" x23 + "art") used across the
test suites is public test data and is allowlisted where it appears.
"""
import os
import re
import sys
import tempfile

SKIP_DIRS = {".git", "build", ".gradle", "node_modules", ".cxx"}
# Third-party research clones (read-only reference, never shipped or
# executed against our code): their test fixtures contain thousands of
# hex-shaped strings. Scanning them drowns real findings in our tree
# (6,447 of 6,463 findings on 11 Dec 2026). Our own research reports
# beside them stay in scope.
SKIP_PATHS = {
    "research-top-wallets/src",
    "research-top-wallets/wave2/src",
    "research-top-wallets/deep-b17b18/src",
}
# The allowlist necessarily quotes the exact strings it excepts (reviewed
# exceptions); scanning it would only ever flag its own entries. The
# BIP-39 wordlist is the dictionary the mnemonic detector matches
# against; scanning it would flag the dictionary itself as one giant
# phrase. Both skips are by exact filename, not by content.
SKIP_FILES = {"secret-scan-allowlist.txt", "bip39-english.txt"}
BINARY_EXTS = {".aar", ".jar", ".apk", ".png", ".jpg", ".jpeg", ".gif", ".webp",
               ".so", ".o", ".class", ".dex", ".ttf", ".otf", ".ico", ".zip", ".gz"}

PATTERNS = [
    ("pem-private-key", re.compile(r"-----BEGIN (?:RSA |EC |OPENSSH |)PRIVATE KEY-----")),
    ("aws-access-key", re.compile(r"AKIA[0-9A-Z]{16}")),
    ("jwt", re.compile(r"eyJ[A-Za-z0-9_-]{10,}\.[A-Za-z0-9_-]{10,}\.[A-Za-z0-9_-]{10,}")),
    ("assigned-secret", re.compile(
        r"(?i)(api[_-]?key|secret|private[_-]?key|passwd|password)\s*[:=]\s*[\"'][^\"'\s]{12,}[\"']")),
    # A 64-hex string is the shape of an EVM private key. Test files
    # are scanned too; known test keys must be allowlisted explicitly.
    ("hex-private-key", re.compile(r"0x[0-9a-fA-F]{64}")),
]

# The same key without the 0x prefix. A bare 64-hex string is also the
# shape of a SHA-256 hash, so a match on a line that labels itself as
# a hash/checksum/digest (etc.) is not flagged — that label is the
# false-positive guard. Every other bare 64-hex match is flagged,
# including in test files: known test keys/vectors must be
# allowlisted explicitly, exactly as for the 0x form. Trivially
# non-secret values (all zeros, one repeated byte) are placeholders,
# not keys, and are not flagged.
BARE_HEX_PRIVATE_KEY = re.compile(r"(?<![0-9a-fA-FxX])[0-9a-fA-F]{64}(?![0-9a-fA-F])")
HASH_CONTEXT = re.compile(
    r"(?i)sha-?256|sha-?512|checksum|\bhash\b|digest|fingerprint|"
    r"txid|tx[_ ]?hash|merkle|etag|integrity|\bcommit\b")


def bare_hex_findings(line):
    """Bare (no 0x) 64-hex values on the line that look like keys."""
    if HASH_CONTEXT.search(line):
        return []
    values = []
    for value in BARE_HEX_PRIVATE_KEY.findall(line):
        lowered = value.lower()
        if lowered == "0" * 64 or lowered == lowered[:2] * 32:
            continue
        values.append(value)
    return values


def load_wordlist(root):
    path = os.path.join(root, "scripts", "bip39-english.txt")
    if not os.path.exists(path):
        return None
    with open(path, encoding="utf-8") as fh:
        return {w.strip() for w in fh if w.strip()}


def mnemonic_runs(lines, wordlist):
    """Runs of >=12 consecutive BIP-39 words, across line breaks.

    A real recovery phrase is 12/15/18/21/24 words drawn entirely from
    the 2048-word list; ordinary prose breaks the run within a few words
    (most English words are not in the list), so this has near-zero
    false positives while catching phrases in any file type. The run
    is tracked over the whole file, not per line, so a phrase split
    across lines (string concatenation, one word per line in a list)
    is caught too. A blank line breaks a run: a phrase does not span
    a paragraph break, and joining paragraphs would only manufacture
    false positives. Runs longer than 48 words are a wordlist/array
    of dictionary words, not a phrase (a phrase is at most 24, plus
    a few adjacent dictionary words in surrounding prose), and are
    not reported.

    Returns [(start_lineno, end_lineno, [words])].
    """
    runs = []
    run = []
    start = end = 0

    def flush():
        if 12 <= len(run) <= 48:
            runs.append((start, end, list(run)))

    for lineno, line in enumerate(lines, 1):
        if not line.strip():
            flush()
            run = []
            continue
        for w in re.findall(r"[a-z]+", line.lower()):
            if w in wordlist:
                if not run:
                    start = lineno
                end = lineno
                run.append(w)
            else:
                flush()
                run = []
    flush()
    return runs


def load_allowlist(root):
    path = os.path.join(root, "scripts", "secret-scan-allowlist.txt")
    entries = []
    if os.path.exists(path):
        with open(path, encoding="utf-8") as fh:
            for line in fh:
                line = line.strip()
                if not line or line.startswith("#"):
                    continue
                parts = [p.strip() for p in line.split("::")]
                if len(parts) >= 2:
                    entries.append((parts[0], parts[1]))
    return entries


def is_allowlisted(allowlist, relpath, line):
    return any(relpath == path and needle in line for path, needle in allowlist)


def scan(root):
    """Returns (scanned, findings, warnings).

    warnings is [(relpath, reason)] for every file not scanned:
    "binary-extension" for known binary types, "unreadable" for
    files that are not valid UTF-8 text or cannot be opened. They
    are reported, never silently skipped (see module docstring).
    """
    allowlist = load_allowlist(root)
    wordlist = load_wordlist(root)
    findings = []
    warnings = []
    scanned = 0
    for dirpath, dirnames, filenames in os.walk(root):
        dirnames[:] = [
            d for d in dirnames
            if d not in SKIP_DIRS
            and os.path.relpath(os.path.join(dirpath, d), root) not in SKIP_PATHS
        ]
        for name in filenames:
            if name in SKIP_FILES:
                continue
            full = os.path.join(dirpath, name)
            rel = os.path.relpath(full, root)
            if os.path.splitext(name)[1].lower() in BINARY_EXTS:
                warnings.append((rel, "binary-extension"))
                continue
            try:
                with open(full, encoding="utf-8", errors="strict") as fh:
                    lines = fh.read().splitlines()
            except (UnicodeDecodeError, OSError):
                warnings.append((rel, "unreadable"))
                continue
            scanned += 1
            if wordlist is not None:
                for start, end, words in mnemonic_runs(lines, wordlist):
                    # Allowlist entries quote a substring of one line;
                    # a phrase split across lines is allowlisted if
                    # the entry matches the joined phrase or any line
                    # the phrase spans.
                    joined = " ".join(words)
                    span = lines[start - 1:end]
                    if is_allowlisted(allowlist, rel, joined) or any(
                            is_allowlisted(allowlist, rel, line) for line in span):
                        continue
                    findings.append((rel, start, "mnemonic-phrase",
                                     lines[start - 1].strip()[:100]))
            for lineno, line in enumerate(lines, 1):
                for kind, pattern in PATTERNS:
                    if pattern.search(line):
                        if is_allowlisted(allowlist, rel, line):
                            continue
                        findings.append((rel, lineno, kind, line.strip()[:100]))
                if bare_hex_findings(line) and not is_allowlisted(allowlist, rel, line):
                    findings.append((rel, lineno, "bare-hex-private-key",
                                     line.strip()[:100]))
    return scanned, findings, warnings


def self_test():
    with tempfile.TemporaryDirectory() as tmp:
        os.makedirs(os.path.join(tmp, "scripts"))
        # Minimal wordlist so the multi-line mnemonic check can run;
        # the wordlist file itself must not be flagged as a phrase.
        with open(os.path.join(tmp, "scripts", "bip39-english.txt"),
                  "w", encoding="utf-8") as fh:
            fh.write("abandon\nabout\nability\n")
        with open(os.path.join(tmp, "planted.txt"), "w", encoding="utf-8") as fh:
            fh.write('val key = "0x59c6995e998f97a5a0044966f0945389dc9e86dae88c7a8412f4603b6b78690d"\n')
            fh.write('api_key = "sk-live-9f8e7d6c5b4a3210fedcba"\n')
            # Same key shape without the 0x prefix (built by stripping
            # it, so this source file does not itself contain a bare
            # 64-hex string for the scanner to flag).
            fh.write('val bare = "'
                     + "0x59c6995e998f97a5a0044966f0945389dc9e86dae88c7a8412f4603b6b78690d"[2:]
                     + '"\n')
            # A labelled SHA-256 hash is not a key and must not flag.
            fh.write("sha256: e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855\n")
        with open(os.path.join(tmp, "phrase.txt"), "w", encoding="utf-8") as fh:
            # 12-word phrase split across two lines.
            fh.write("abandon abandon abandon abandon abandon abandon\n")
            fh.write("abandon abandon abandon abandon abandon about\n")
        with open(os.path.join(tmp, "image.png"), "wb") as fh:
            fh.write(b"\x89PNG\r\n\x1a\n")
        with open(os.path.join(tmp, "blob.dat"), "wb") as fh:
            fh.write(b"\xff\xfe\x00\x01not utf-8")
        scanned, findings, warnings = scan(tmp)
        kinds = {k for _, _, k, _ in findings}
        assert scanned >= 1, "self-test scanned nothing"
        assert "hex-private-key" in kinds, f"self-test missed planted key: {findings}"
        assert "assigned-secret" in kinds, f"self-test missed planted api_key: {findings}"
        assert "bare-hex-private-key" in kinds, f"self-test missed bare key: {findings}"
        assert "mnemonic-phrase" in kinds, f"self-test missed split phrase: {findings}"
        assert not any("sha256" in snippet for _, _, _, snippet in findings), \
            f"self-test flagged a labelled hash: {findings}"
        reasons = {reason for _, reason in warnings}
        assert "binary-extension" in reasons, f"self-test missed binary warning: {warnings}"
        assert "unreadable" in reasons, f"self-test missed unreadable warning: {warnings}"
        print(f"self-test OK: planted secrets caught ({len(findings)} findings, "
              f"{len(warnings)} skipped-file warnings, in {scanned} scanned files)")
    return 0


USAGE = """Usage:
    python3 scripts/secret_scan.py [root]        # scan (default: repo root)
    python3 scripts/secret_scan.py --self-test   # prove the scanner works
    python3 scripts/secret_scan.py --help        # this text; scans nothing

Unknown options and a nonexistent root are errors (exit 2),
never a clean scan of zero files."""


def main(argv):
    args = argv[1:]
    if args in (["--help"], ["-h"]):
        print(USAGE)
        return 0
    if args == ["--self-test"]:
        return self_test()
    if len(args) > 1 or (args and args[0].startswith("-")):
        print(f"unknown argument(s): {' '.join(args)}\n\n{USAGE}", file=sys.stderr)
        return 2
    root = os.path.abspath(args[0]) if args else os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
    if not os.path.isdir(root):
        print(f"error: scan root is not a directory: {root}", file=sys.stderr)
        return 2
    scanned, findings, warnings = scan(root)
    print(f"scanned {scanned} files under {root}")
    if warnings:
        # Warn, do not fail (see module docstring): skipped coverage
        # is visible, known binaries do not keep CI permanently red.
        print(f"WARNING: {len(warnings)} file(s) not scanned:")
        for rel, reason in warnings:
            print(f"  {rel} [{reason}]")
    if findings:
        print(f"FOUND {len(findings)} potential secret(s):")
        for rel, lineno, kind, snippet in findings:
            print(f"  {rel}:{lineno} [{kind}] {snippet}")
        return 1
    print("clean: no potential secrets found")
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv))
