import { expect, test } from '@playwright/test';
import { randomBytes } from 'node:crypto';
import { api, apiLogin, e2eFixturePrefix, e2eRunId, readAdminCredentials, signOutUi } from '../../support/campusflow';

test.describe('current CampusFlow account and language surfaces', () => {
  test('rejects an invalid login through the real auth API', async ({ page }) => {
    const credentials = await readAdminCredentials();
    await page.goto('/login');
    await page.locator('.cf-language select').selectOption('en');
    await page.locator('#cf-email').fill(credentials.email);
    await page.locator('#cf-password').fill(`invalid-${e2eRunId()}`);
    const responsePromise = page.waitForResponse(
      response => new URL(response.url()).pathname === '/api/auth/login' && response.request().method() === 'POST',
    );
    await page.getByRole('button', { name: 'Sign in', exact: true }).click();
    expect((await responsePromise).status()).toBe(401);
    await expect(page.locator('#cf-login-error')).toHaveText('Email or password is incorrect.');
  });

  test('registers by invitation, edits the current profile, and saves kk/ru/en preferences', async ({ page, request }) => {
    const runTag = `${e2eFixturePrefix()}-${e2eRunId()}-${randomBytes(5).toString('hex')}`;
    const email = `${runTag}-profile@example.test`;
    const password = randomBytes(24).toString('base64url');
    const admin = await apiLogin(request, await readAdminCredentials());
    const invitation = await api<{ inviteUrl: string }>(request, admin.token, 'POST', '/api/admin/invitations', 201, {
      email,
      role: 'STUDENT',
      preferredLocale: 'en',
    });
    const invitePath = new URL(invitation.inviteUrl);
    await page.goto(`/register${invitePath.search}`);
    await page.locator('.cf-language select').selectOption('en');
    await expect(page.locator('#cf-invited-email')).toHaveValue(email);
    await page.locator('#cf-firstName').fill('E2E');
    await page.locator('#cf-lastName').fill(runTag);
    await page.locator('#cf-password').fill(password);
    await page.locator('#cf-confirm-password').fill(password);
    const registrationResponse = page.waitForResponse(
      response => new URL(response.url()).pathname === '/api/auth/register' && response.request().method() === 'POST',
    );
    await page.getByRole('button', { name: 'Create account', exact: true }).click();
    expect((await registrationResponse).status()).toBe(201);
    await expect(page.getByRole('status')).toContainText('Account created. You can sign in.');
    await page.locator('#cf-main').getByRole('link', { name: 'Sign in', exact: true }).click();
    await page.locator('#cf-email').fill(email);
    await page.locator('#cf-password').fill(password);
    await page.getByRole('button', { name: 'Sign in', exact: true }).click();
    await expect(page).toHaveURL(/\/$/);

    await page.goto('/account/profile');
    await expect(page.getByRole('heading', { name: 'Profile', exact: true })).toBeVisible();
    await page.locator('#cf-firstName').fill('E2E edited');
    for (const locale of ['ru', 'kk', 'en'] as const) {
      await page.locator('#cf-profile-locale').selectOption(locale);
      const profileResponse = page.waitForResponse(
        response => new URL(response.url()).pathname === '/api/account' && response.request().method() === 'PUT',
      );
      await page.locator('.cf-profile form .cf-primary').click();
      expect((await profileResponse).status()).toBe(200);
      await expect(page.locator('html')).toHaveAttribute('lang', locale);
      await expect(page.locator('#cf-profile-locale')).toHaveValue(locale);
      await expect(page.getByRole('status')).toBeVisible();
    }
    await signOutUi(page);
  });
});
