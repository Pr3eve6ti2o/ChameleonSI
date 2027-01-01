// Lane T checks (2026-12-30): A-SC11 CI tool installs are
// hash-locked, A-SC21 captcha vendored code is pinned, GD-26
// .gitattributes. Each checker is exercised on the real tree
// and on mutated inputs so a vacuous pass cannot hide.
import assert from 'node:assert/strict';
import { execFileSync } from 'node:child_process';
import { mkdtempSync, mkdirSync, readFileSync, writeFileSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { dirname, join } from 'node:path';
import { describe, test } from 'node:test';
import { fileURLToPath } from 'node:url';
import {
  checkCiToolInstalls,
  checkWorkflowText,
} from '../scripts/check-ci-tool-installs.mjs';
import { checkCaptchaVendorPins } from '../scripts/check-captcha-vendor-pins.mjs';

const root = join(dirname(fileURLToPath(import.meta.url)), '..');

describe('check-ci-tool-installs (A-SC11)', () => {
  test('the real workflows pass', () => {
    const { files, failures } = checkCiToolInstalls(root);
    assert.ok(files >= 8);
    assert.deepEqual(failures, []);
  });

  test('unlocked pip install fails', () => {
    const failures = checkWorkflowText(
      'x.yml',
      'run: python -m pip install semgrep==1.190.0\n',
    );
    assert.equal(failures.length, 1);
    assert.match(failures[0], /not hash-locked/);
  });

  test('hash-locked pip install passes', () => {
    const failures = checkWorkflowText(
      'x.yml',
      'run: python -m pip install --require-hashes -r requirements-audit.lock\n',
    );
    assert.deepEqual(failures, []);
  });

  test('npx --yes download fails, comment mention passes', () => {
    assert.equal(
      checkWorkflowText('x.yml', 'run: npx --yes markdownlint-cli2@0.24.2\n')
        .length,
      1,
    );
    assert.deepEqual(
      checkWorkflowText('x.yml', '# never use npx --yes here\nrun: true\n'),
      [],
    );
  });

  test('curl download needs sha256sum -c in the same step', () => {
    const bad = checkWorkflowText(
      'x.yml',
      '- name: Get tool\n  run: curl -sSL -o /tmp/tool.tgz https://example.com/tool.tgz\n',
    );
    assert.equal(bad.length, 1);
    const good = checkWorkflowText(
      'x.yml',
      '- name: Get tool\n  run: |\n    curl -sSL -o /tmp/tool.tgz https://example.com/tool.tgz\n    echo "abc  /tmp/tool.tgz" | sha256sum -c -\n',
    );
    assert.deepEqual(good, []);
  });

  test('go install and action pins must be exact', () => {
    assert.equal(
      checkWorkflowText('x.yml', 'run: go install example.com/tool@latest\n')
        .length,
      1,
    );
    assert.deepEqual(
      checkWorkflowText('x.yml', 'run: go install example.com/tool@v1.2.3\n'),
      [],
    );
    assert.equal(
      checkWorkflowText('x.yml', '- uses: actions/checkout@v7\n').length,
      1,
    );
    assert.deepEqual(
      checkWorkflowText(
        'x.yml',
        '- uses: actions/checkout@3d3c42e5aac5ba805825da76410c181273ba90b1\n',
      ),
      [],
    );
  });
});

describe('check-captcha-vendor-pins (A-SC21)', () => {
  test('the real tree passes with all sets pinned', () => {
    const { sets, files, failures } = checkCaptchaVendorPins(root);
    assert.equal(sets, 4);
    assert.equal(files, 111);
    assert.deepEqual(failures, []);
  });

  test('a drifted vendored file fails', () => {
    const scratch = mkdtempSync(join(tmpdir(), 'chameleonkit-captcha-pins-'));
    mkdirSync(join(scratch, 'captcha/vendors/' + 'trawl'), { recursive: true });
    mkdirSync(join(scratch, 'captcha/guides'), { recursive: true });
    writeFileSync(join(scratch, 'captcha/vendors/' + 'trawl/a.ts'), 'drifted\n');
    writeFileSync(
      join(scratch, 'captcha/README.md'),
      'Modified files: none\n\n## Notes\n',
    );
    writeFileSync(
      join(scratch, 'captcha/vendors-manifest.json'),
      JSON.stringify({
        sets: [
          {
            id: 'trawl',
            upstream: 'https://github.com/germondai/trawl',
            licence: 'AGPL-3.0',
            pinnedCommit: '38e4b21de1061ea531cf711fec5efa5ac46ef9ee',
            pinEvidence: 'test',
            files: [
              {
                path: 'captcha/vendors/' + 'trawl/a.ts',
                sha256: '0'.repeat(64),
                bytes: 8,
                modifiedInRepo: false,
              },
            ],
          },
        ],
      }),
    );
    const { failures } = checkCaptchaVendorPins(scratch);
    assert.ok(failures.some((f) => f.includes('drifted from its pin')));
  });

  test('an unpinned vendored file fails', () => {
    const scratch = mkdtempSync(join(tmpdir(), 'chameleonkit-captcha-pins-'));
    mkdirSync(join(scratch, 'captcha/vendors/' + 'trawl'), { recursive: true });
    writeFileSync(join(scratch, 'captcha/vendors/' + 'trawl/new.ts'), 'new\n');
    writeFileSync(
      join(scratch, 'captcha/README.md'),
      'Modified files: none\n\n## Notes\n',
    );
    writeFileSync(
      join(scratch, 'captcha/vendors-manifest.json'),
      JSON.stringify({ sets: [] }),
    );
    const { failures } = checkCaptchaVendorPins(scratch);
    assert.ok(failures.some((f) => f.includes('not pinned')));
  });
});

describe('.gitattributes (GD-26)', () => {
  test('text is LF and binaries are marked binary', () => {
    const attr = (path) =>
      execFileSync('git', ['-C', root, 'check-attr', 'text', 'eol', '--', path], {
        encoding: 'utf8',
      });
    assert.match(attr('README.md'), /text: auto/);
    assert.match(attr('README.md'), /eol: lf/);
    assert.match(attr('apps/android/ChameleonSI-0.10.88.apk'), /text: unset/);
    assert.match(attr('apps/web/public/wallet-core.wasm'), /text: unset/);
    // gradlew.bat keeps its exact CRLF bytes (-text).
    assert.match(attr('apps/android/gradlew.bat'), /text: unset/);
    const text = readFileSync(join(root, '.gitattributes'), 'utf8');
    assert.match(text, /^\* text=auto eol=lf$/m);
  });
});
