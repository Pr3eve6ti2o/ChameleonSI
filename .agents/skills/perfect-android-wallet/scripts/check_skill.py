#!/usr/bin/env python3
"""Skill structure check (skillupgrade080, strengthened
skillcrossverify081). Can check: required files present and
non-empty, required markers, placeholders in Markdown files,
version citation against version.properties when reachable,
both skill copies identical as a full tree. Cannot check
on-chain balances; balance honesty can be checked by unit
tests, the gate and the live tour."""
import hashlib, pathlib, re, sys
root = pathlib.Path(__file__).resolve().parent.parent
notes = []
def read(rel):
    p = root / rel
    return p.read_text(errors="ignore") if p.exists() else ""
required = {
    "SKILL.md": ["name: perfect-android-wallet", "swaprow080",
                 "nochips079", "swapfrom081", "route084", "skillcheck085", "Details only", "smart routing",
                 "bounded", "News", "Learn", "frozen four"],
    "templates/TEMPLATES.md": ["T1", "T2", "T3", "T4", "T5", "T6",
                               "SwapPanelHeader", "SmartRouting",
                               "Any supplied template", "mapping table"],
    "references/BEHAVIOUR.md": ["News and Learn are separate",
                                "smart routing", "bounded chain ripple"],
    "references/BUILD-AND-VERIFY.md": ["Definition of done",
                                       "Test checklist", "check_skill.py"],
    "references/DESIGN-VALUES.md": ["Theme.kt", "MoneyPanelHeaderHeight"],
    "lessons.md": ["nochips079", "swaprow080", "swapfrom081",
                   "skillcrossverify081", "route084", "skillcheck085"],
    "scripts/check_skill.py": ["skillcrossverify081"],
}
for rel, markers in required.items():
    text = read(rel)
    if not text.strip():
        notes.append(f"{rel} cannot be read as non-empty")
        continue
    for marker in markers:
        if marker not in text:
            notes.append(f"{rel} cannot show marker {marker!r}")
for md in sorted(root.rglob("*.md")):
    if "{{" in md.read_text(errors="ignore"):
        notes.append(f"{md.relative_to(root)} contains a placeholder")
# version citation, when version.properties can be reached
candidates = [root.parents[2] / "version.properties",
              pathlib.Path.home() / "workspace/wallet-app/version.properties"]
version_file = next((c for c in candidates if c.exists()), None)
if version_file is not None:
    props = version_file.read_text(errors="ignore")
    name = re.search(r"^versionName=(\S+)", props, re.M)
    code = re.search(r"^versionCode=(\S+)", props, re.M)
    skill = read("SKILL.md")
    start = skill.find("Current state addendum")
    end = skill.find("Fresh-agent gap fixes", start)
    addendum = skill[start:end] if 0 <= start < end else ""
    if name and name.group(1) not in addendum:
        notes.append(f"current-state addendum cannot show version {name.group(1)}")
    if code and f"code{code.group(1)}" not in addendum:
        notes.append(f"current-state addendum cannot show code{code.group(1)}")
else:
    print("note: version.properties cannot be reached from here; "
          "version citation check can run in the wallet tree")
# both copies identical as a full tree, from either copy
def tree(base):
    return {str(f.relative_to(base)): hashlib.sha256(f.read_bytes()).hexdigest()
            for f in sorted(base.rglob("*")) if f.is_file()}
copies = [pathlib.Path.home() / "workspace/wallet-app/.agents/skills/perfect-android-wallet",
          pathlib.Path.home() / "workspace/custom-skills/perfect-android-wallet"]
present = [c for c in copies if c.exists()]
if len(present) == 2 and tree(present[0]) != tree(present[1]):
    notes.append("both skill copies cannot be read as identical trees")
if notes:
    print("skill check: cannot proceed: " + "; ".join(notes))
    sys.exit(1)
print("skill check: can proceed:", root)
