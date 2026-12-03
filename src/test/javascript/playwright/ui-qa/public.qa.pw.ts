import { expect, test } from '@playwright/test';
import { installMockApi } from './mock-api';
import { attachErrorRecorder, checkDesktopAndMobile, maybeCaptureScreenshot, switchLocale } from './qa-helpers';

test.describe('UI-QA PUBLIC flows (INVITE-01, FEAT-10, CF-PWA-ICONS)', () => {
  test('login invite-only notice, register token flow, showcase search/detail, and PWA manifest icons', async ({ page }) => {
    const errors = attachErrorRecorder(page);
    const api = await installMockApi(page, 'PUBLIC', 'ru');

    // 1. /login: invite-only notice, showcase link, keyboard skip link, locales
    await page.goto('/login');
    await expect(page.getByRole('heading', { level: 1 })).toBeVisible();
    await expect(page.locator('a[href="/register"], a[href="/account/register"]')).toHaveCount(0);
    await expect(page.locator('a[href="/showcase"]').first()).toBeVisible();
    await expect(page.locator('.cf-account-panel')).toContainText(/приглашени/i);

    // Keyboard accessibility: skip link moves focus to #cf-main
    await page.keyboard.press('Tab');
    const skipLink = page.locator('.cf-skip');
    await expect(skipLink).toBeFocused();
    await skipLink.click();
    await expect(page.locator('#cf-main')).toBeFocused();

    await checkDesktopAndMobile(page, 'PUBLIC /login [ru]');
    await switchLocale(page, 'kk');
    await expect(page.locator('.cf-account-panel')).toContainText(/шақыру/i);
    await checkDesktopAndMobile(page, 'PUBLIC /login [kk]');
    await switchLocale(page, 'en');
    await expect(page.locator('.cf-account-panel')).toContainText(/invitation/i);
    await checkDesktopAndMobile(page, 'PUBLIC /login [en]');
    await switchLocale(page, 'ru');

    // 2. /register without token -> invite-only message, with valid token -> email preview & URL cleaned
    await page.goto('/register');
    await expect(page.locator('.cf-account-panel')).toContainText(/приглашени/i);
    await expect(page.locator('.cf-account-panel a[href="/login"]')).toBeVisible();
    await checkDesktopAndMobile(page, 'PUBLIC /register (no token)');

    await page.goto('/register?invite=valid-qa-token');
    await expect(page.locator('.cf-account-panel input[readonly]')).toHaveValue('invited.head@campusflow.test');
    expect(new URL(page.url()).searchParams.get('invite')).toBeNull();
    await checkDesktopAndMobile(page, 'PUBLIC /register (valid token)');

    // 3. /showcase: list, filter by category, search, open detail
    await page.goto('/showcase');
    await expect(page.locator('.cf-showcase-card')).toHaveCount(2);
    await maybeCaptureScreenshot(page, 'uiqa-01-public-showcase.png');
    await checkDesktopAndMobile(page, 'PUBLIC /showcase [ru]');

    await page.locator('.cf-showcase-filters select').selectOption('1');
    await expect(page.locator('.cf-showcase-card')).toHaveCount(1);
    await expect(page.locator('.cf-showcase-card')).toContainText('Kazakh Speech Summarizer');

    await page.locator('.cf-showcase-filters select').selectOption('');
    await page.locator('.cf-showcase-filters input[type="search"]').fill('Smart');
    await page.locator('.cf-showcase-filters button[type="submit"]').click();
    await expect(page.locator('.cf-showcase-card')).toHaveCount(1);
    await expect(page.locator('.cf-showcase-card')).toContainText('Smart Campus Navigation');

    // 4. /showcase/102: detail & external demo link
    await page.locator('.cf-showcase-card a').first().click();
    await expect(page).toHaveURL(/\/showcase\/102$/);
    await expect(page.getByRole('heading', { level: 1 })).toContainText('Smart Campus Navigation');
    const demoLink = page.locator('a[href="https://demo.campusflow.example/smart-nav"]');
    await expect(demoLink).toBeVisible();
    await expect(demoLink).toHaveAttribute('target', '_blank');
    await expect(demoLink).toHaveAttribute('rel', /noopener/);
    await expect(demoLink).toHaveAttribute('rel', /noreferrer/);
    await checkDesktopAndMobile(page, 'PUBLIC /showcase/102 [ru]');

    await switchLocale(page, 'kk');
    await checkDesktopAndMobile(page, 'PUBLIC /showcase/102 [kk]');
    await switchLocale(page, 'en');
    await checkDesktopAndMobile(page, 'PUBLIC /showcase/102 [en]');

    // 5. PWA manifest & /content/images/*.png HTTP 200
    const manifestLink = page.locator('link[rel="manifest"]');
    await expect(manifestLink).toHaveAttribute('href', /.+/);
    const manifestHref = (await manifestLink.getAttribute('href')) ?? '';
    const manifestRes = await page.request.get(manifestHref);
    expect(manifestRes.status(), `Manifest ${manifestHref} should return 200`).toBe(200);
    const manifestJson = (await manifestRes.json()) as { icons: { src: string; sizes: string; type: string }[] };
    expect(manifestJson.icons.length).toBeGreaterThanOrEqual(4);
    for (const icon of manifestJson.icons) {
      expect(icon.src).toMatch(/^\/content\/images\/jhipster_family_member_3_head-\d+\.png$/);
      const iconRes = await page.request.get(icon.src);
      expect(iconRes.status(), `Icon ${icon.src} should return 200`).toBe(200);
      expect(iconRes.headers()['content-type'] ?? '').toContain('image/png');
      expect((await iconRes.body()).byteLength).toBeGreaterThan(1000);
    }

    api.assertNoUnhandledRequests();
    errors.assertClean();
  });
});
