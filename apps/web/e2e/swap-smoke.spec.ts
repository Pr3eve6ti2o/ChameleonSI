import { expect, test } from '@playwright/test';
import { setupMaskedScreenshots } from './helpers';

setupMaskedScreenshots();

// E2E-21 — Swap browser smoke (deep-test 2026-12-27, Lane C).
// The live /swap page crashed for every user with
// "ReferenceError: Buffer is not defined": the swap chunk bundled
// @ton/core, which touches Node's Buffer at module init, and no
// polyfill shipped. Node-based unit tests cannot catch that class
// (Node provides Buffer), and gates stayed green while the page
// was dead. This spec loads the production build's /swap route in
// a real browser and asserts the screen renders with no page
// error and no error-boundary fallback. No wallet is created and
// nothing is quoted, signed or broadcast.
test('E2E-21 swap route loads in a real browser (no Buffer crash)', async ({
  page,
}) => {
  const pageErrors: string[] = [];
  page.on('pageerror', (error) => {
    pageErrors.push(error.message);
  });

  await page.goto('/swap');

  // The no-wallet Swap screen, not the error boundary.
  await expect(
    page.getByRole('heading', { name: 'Swap', exact: true }),
  ).toBeVisible();
  await expect(page.getByText('No wallet yet.')).toBeVisible();
  await expect(
    page.getByRole('link', { name: 'Create a wallet' }),
  ).toBeVisible();
  await expect(page.getByText('Unable to show your wallet')).toHaveCount(0);
  expect(pageErrors).toEqual([]);
});
