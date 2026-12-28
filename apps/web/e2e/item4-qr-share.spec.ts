// UI/UX fixes, item 4 — sharing creates and shares the QR as a real
// PNG image, and the downloaded file decodes to the payment URI.
//
// Headless Chromium has no navigator.share, so the Share button takes
// the download fallback — which is exactly what this spec proves:
// the downloaded artifact is a genuine PNG whose QR payload is the
// same payment URI the on-screen QR encodes (read from the SVG's
// <title>, the value qrcode.react was given).
import { expect, test } from '@playwright/test';
import { readFile } from 'node:fs/promises';
import jsQR from 'jsqr';
import {
  createTestWallet,
  gotoInApp,
  pickChain,
  setupMaskedScreenshots,
  unlockIfLocked,
} from './helpers';
import { decodePng } from './png-decode';

setupMaskedScreenshots();

test('E2E-13 shared/downloaded QR is a real PNG encoding the payment URI', async ({
  page,
}) => {
  test.setTimeout(180_000);
  await createTestWallet(page);
  await gotoInApp(page, 'Receive');
  await unlockIfLocked(page);
  // The network step is the shared chain picker (combobox,
  // id 'receive-chain'), not chain buttons — no /Ethereum ETH/
  // button exists, so the old click timed out waiting for it.
  await pickChain(page, 'receive-chain', 'eth', 'Ethereum', {
    assertValue: false,
  });
  // Batch 3: no wizard — the QR for the picked network is already
  // on screen; the token list sits behind its disclosure.

  // Ground truth: the payment URI the on-screen QR was rendered from.
  // 1C-F14: read it through the QR svg's role, not a theme class —
  // qrcode.react renders the code as <svg role="img"><title>{uri},
  // so the accessible name IS the URI and no bg-paper coupling
  // survives a restyle. The svg's text content is the title alone
  // (its paths carry no text).
  // Iteration 28: the QR svg accessible name is descriptive
  // ("QR code for receiving ETH on Ethereum"); the payment URI is
  // the svg <title> text.
  const qrCode = page
    .getByRole('img', { name: /^QR code for receiving/ })
    .first();
  await expect(qrCode).toBeAttached({ timeout: 15_000 });
  const expectedUri = (
    (await qrCode.locator('title').textContent()) ?? ''
  ).trim();
  expect(expectedUri.startsWith('ethereum:0x')).toBe(true);

  // Share in headless Chromium has no navigator.share, so it falls
  // back to downloading the PNG — and says so.
  const shareDownload = page.waitForEvent('download', { timeout: 30_000 });
  await page.getByRole('button', { name: 'Share', exact: true }).click();
  const shared = await shareDownload;
  expect(shared.suggestedFilename()).toMatch(/\.png$/);
  await expect(
    page.getByRole('status').filter({ hasText: 'downloaded' }),
  ).toBeVisible();
  const sharedPath = `test-results/lane-b/${shared.suggestedFilename()}`;
  await shared.saveAs(sharedPath);

  const sharedBytes = await readFile(sharedPath);
  expect(sharedBytes.subarray(0, 8).toString('hex')).toBe('89504e470d0a1a0a');
  const sharedPixels = decodePng(sharedBytes);
  const sharedCode = jsQR(sharedPixels.data, sharedPixels.width, sharedPixels.height);
  expect(sharedCode, 'shared PNG must decode as a QR code').not.toBeNull();
  expect(sharedCode!.data).toBe(expectedUri);

  // Owner visual polish (2026-12-27/28) removed Receive's Advanced
  // contents entirely, including the Download card button; Share
  // (with its download fallback above) is the only PNG path now.
  // Assert the removed UI stays removed instead of clicking it.
  await expect(page.locator('summary', { hasText: 'Advanced' })).toHaveCount(0);
  await expect(
    page.getByRole('button', { name: 'Download card' }),
  ).toHaveCount(0);

  await page.screenshot({ path: 'test-results/lane-b/item4-receive-1919.png' });
  await page.setViewportSize({ width: 390, height: 844 });
  await page.waitForTimeout(500);
  await page.screenshot({ path: 'test-results/lane-b/item4-receive-390.png' });
});
