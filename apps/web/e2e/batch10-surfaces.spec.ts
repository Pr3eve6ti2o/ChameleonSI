// Batch 10 surfaces (E2E-20): the UI-upgrade screens that had no
// end-to-end coverage — the mobile More sheet (with its dialog
// keyboard behaviour), the NFT Preview, the plain Receive QR card,
// the Security sections and Buy with no provider configured.
// Mocked mode is the default (network-fixtures); the same spec runs
// live under E2E_LIVE=1, where a fresh empty wallet still shows the
// NFT Preview and an unconfigured Buy build still shows the honest
// panel. Disposable wallet only, created by the app under test.
import { expect, test } from '@playwright/test';
import {
  createTestWallet,
  gotoInApp,
  setupMaskedScreenshots,
  unlockIfLocked,
} from './helpers';

setupMaskedScreenshots();

test('More sheet is a modal dialog: focus in, Escape closes, focus back', async ({
  page,
}) => {
  await page.setViewportSize({ width: 412, height: 915 });
  await page.goto('/');
  const more = page.getByRole('button', { name: 'More', exact: true });
  await expect(more).toBeVisible({ timeout: 30_000 });
  await more.click();
  const sheet = page.getByRole('dialog', { name: 'More' });
  await expect(sheet).toBeVisible();
  await expect(sheet.getByRole('link', { name: 'Swap' })).toBeVisible();
  await expect(sheet.getByRole('link', { name: 'Security' })).toBeVisible();
  // Focus moved inside the sheet on open.
  const focusInside = await page.evaluate(() => {
    const dialog = document.querySelector('#more-menu');
    return dialog !== null && dialog.contains(document.activeElement);
  });
  expect(focusInside).toBe(true);
  await page.keyboard.press('Escape');
  await expect(sheet).toHaveCount(0);
  // Focus returned to the More button.
  const focusBack = await page.evaluate(
    () => document.activeElement?.textContent === 'More',
  );
  expect(focusBack).toBe(true);
});

test('Security sections, Buy unconfigured, Receive plain QR, NFT display', async ({
  page,
}) => {
  test.setTimeout(240_000);
  await createTestWallet(page);
  await page.goto('/');
  await unlockIfLocked(page);

  // Security: grouped sections under real headings.
  await gotoInApp(page, 'Security');
  await expect(
    page.getByRole('heading', { name: 'Settings', level: 1 }),
  ).toBeVisible({ timeout: 30_000 });
  for (const section of ['Password', 'Recovery', 'Danger zone']) {
    await expect(
      page.getByRole('heading', { name: section, level: 2 }),
    ).toBeVisible();
  }
  await expect(
    page.getByRole('switch', { name: 'Auto-lock' }),
  ).toBeVisible();
  await expect(page).toHaveTitle(/Security & backup/);

  // Buy: no provider configured in this build — one honest panel
  // with the Receive alternative, never a dead provider button.
  await page.goto('/buy');
  await unlockIfLocked(page);
  await expect(page.getByText("Buy is not available in this build.")).toBeVisible({
    timeout: 30_000,
  });
  await expect(
    page.getByRole('link', { name: 'Receive instead' }),
  ).toBeVisible();

  // Receive: one plain QR card, Copy + Share, network warning.
  await gotoInApp(page, 'Receive');
  const qrCard = page.locator('[data-testid="qr-card"]');
  await expect(qrCard).toBeVisible({ timeout: 30_000 });
  await expect(qrCard.locator('svg').first()).toBeVisible();
  await expect(
    page.getByRole('button', { name: 'Copy receiving address' }),
  ).toBeVisible();
  await expect(page.getByRole('button', { name: 'Share' })).toBeVisible();
  await expect(page.getByText(/only\. Other networks can't be recovered\./)).toBeVisible();

  // NFTs: BH-07 — the third-party display collection is hidden
  // by default on a fresh wallet, so other people's NFTs never
  // show unasked; the existing Restore control is the opt-in.
  await gotoInApp(page, 'Assets');
  await page.getByRole('button', { name: 'NFTs', exact: true }).click();
  await expect(page.getByText(/Display items removed\./)).toBeVisible({
    timeout: 60_000,
  });
  await expect(
    page.getByText(/You do not hold these NFTs — shown from a watch address/),
  ).toHaveCount(0);
});
