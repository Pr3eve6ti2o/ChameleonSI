#!/usr/bin/env node
// generate-changelog.mjs — DEV-33 automated changelog draft.
//
// CHANGELOG.md entries are hand-curated: each names the date, the
// main commit, the gate figures at that tip and the live bundle.
// A generator cannot know the gate figures, so this script does
// the mechanical half only — it drafts the grouped commit list
// for a range, in the changelog's voice, for a human to paste
// under [Unreleased] and finish. It never edits CHANGELOG.md.
//
// Commits are grouped by their conventional-commit prefix
// (feat/fix/docs/...); subjects without a recognised prefix land
// under Other, verbatim, so nothing is silently dropped. Merge
// commits and the activity-timeline regenerations are excluded:
// they are bookkeeping, not changes a reader acts on.
//
// Usage:
//   node scripts/generate-changelog.mjs [--from <ref>]
//     [--to <ref>] [--date <YYYY-MM-DD>]
//
// --from defaults to the nearest reachable tag, or the root
// commit when no tag is reachable; --to defaults to HEAD.
import { execFileSync } from 'node:child_process';
import { dirname, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';

const root = resolve(dirname(fileURLToPath(import.meta.url)), '..');

const GROUPS = [
  ['feat', 'Added'],
  ['fix', 'Fixed'],
  ['perf', 'Performance'],
  ['refactor', 'Changed'],
  ['docs', 'Documentation'],
  ['test', 'Tests'],
  ['build', 'Build'],
  ['ci', 'CI'],
  ['chore', 'Chores'],
  ['style', 'Style'],
  ['revert', 'Reverted'],
];
const GROUP_TITLES = new Map(GROUPS);

/** True for bookkeeping commits excluded from the draft. Pure. */
export function isBookkeeping(subject) {
  return /regenerate activity timeline/i.test(subject);
}

/**
 * Parse `git log --format=%h%x09%s` output into
 * [{ hash, subject }]. Pure.
 */
export function parseCommits(text) {
  return text
    .split('\n')
    .filter(Boolean)
    .map((line) => {
      const tab = line.indexOf('\t');
      return tab === -1
        ? { hash: '', subject: line }
        : { hash: line.slice(0, tab), subject: line.slice(tab + 1) };
    })
    .filter((commit) => !isBookkeeping(commit.subject));
}

/**
 * Group commits by conventional prefix. Returns an ordered
 * [{ title, entries: [{ hash, text }] }] with Other last.
 * Pure.
 */
export function groupCommits(commits) {
  const buckets = new Map(GROUPS.map(([, title]) => [title, []]));
  buckets.set('Other', []);
  for (const commit of commits) {
    const match = commit.subject.match(
      /^([a-z]+)(?:\(([^)]+)\))?!?:\s*(.+)$/,
    );
    const title = match ? GROUP_TITLES.get(match[1]) : undefined;
    if (title) {
      const scope = match[2] ? `${match[2]}: ` : '';
      buckets.get(title).push({ hash: commit.hash, text: scope + match[3] });
    } else {
      buckets.get('Other').push({ hash: commit.hash, text: commit.subject });
    }
  }
  return [...buckets.entries()]
    .filter(([, entries]) => entries.length)
    .map(([title, entries]) => ({ title, entries }));
}

/** Render the grouped draft as Markdown. Pure. */
export function renderChangelog(groups, { from, to, date } = {}) {
  const lines = [
    `## [Unreleased]${date ? ` — draft ${date}` : ''}`,
    '',
    `Draft generated from \`${from}..${to}\` by ` +
      '`scripts/generate-changelog.mjs` (DEV-33). Finish by hand: ' +
      'add the date, the main commit, the gate figures at that tip ' +
      'and the live bundle, as the entries below do.',
    '',
  ];
  if (!groups.length) lines.push('No commits in range.', '');
  for (const group of groups) {
    lines.push(`### ${group.title}`, '');
    for (const entry of group.entries) {
      lines.push(`- ${entry.text} (\`${entry.hash}\`)`);
    }
    lines.push('');
  }
  return lines.join('\n');
}

function git(args) {
  return execFileSync('git', args, { cwd: root, encoding: 'utf8' }).trim();
}

function defaultFrom(to) {
  try {
    return git(['describe', '--tags', '--abbrev=0', to]);
  } catch {
    return git(['rev-list', '--max-parents=0', to]).split('\n')[0];
  }
}

function main(argv) {
  const args = { from: null, to: 'HEAD', date: null };
  for (let i = 0; i < argv.length; i += 1) {
    if (argv[i] === '--from') args.from = argv[++i];
    else if (argv[i] === '--to') args.to = argv[++i];
    else if (argv[i] === '--date') args.date = argv[++i];
    else throw new Error(`unknown argument: ${argv[i]}`);
  }
  const from = args.from ?? defaultFrom(args.to);
  const log = git([
    'log',
    '--no-merges',
    '--format=%h%x09%s',
    `${from}..${args.to}`,
  ]);
  const groups = groupCommits(parseCommits(log));
  console.log(renderChangelog(groups, { from, to: args.to, date: args.date }));
}

if (process.argv[1] === fileURLToPath(import.meta.url)) {
  try {
    main(process.argv.slice(2));
  } catch (error) {
    console.error(`generate-changelog: ${error.message}`);
    process.exitCode = 2;
  }
}
