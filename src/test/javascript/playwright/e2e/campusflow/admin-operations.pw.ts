import { expect, test } from '@playwright/test';
import { randomBytes } from 'node:crypto';
import { api, apiLogin, e2eFixturePrefix, e2eRunId, readAdminCredentials, signInUi } from '../../support/campusflow';

test('admin creates a real mentor from the current Users screen', async ({ page, request }) => {
  const credentials = await readAdminCredentials();
  const admin = await apiLogin(request, credentials);
  const adminProfile = await api<{ preferredLocale: 'kk' | 'ru' | 'en' }>(request, admin.token, 'GET', '/api/account', 200);
  const labels = {
    en: { title: 'Users', create: 'Create user', save: 'Save user', saved: 'User saved.' },
    ru: { title: 'Пользователи', create: 'Создать пользователя', save: 'Сохранить пользователя', saved: 'Пользователь сохранён.' },
    kk: { title: 'Пайдаланушылар', create: 'Пайдаланушы жасау', save: 'Пайдаланушыны сақтау', saved: 'Пайдаланушы сақталды.' },
  }[adminProfile.preferredLocale];
  const suffix = `${e2eFixturePrefix()}-${e2eRunId()}-${randomBytes(5).toString('hex')}`;
  const email = `${suffix}-admin-ui@example.test`;
  const password = randomBytes(24).toString('base64url');

  await signInUi(page, credentials);
  await page.goto('/admin/users');
  await expect(page.getByRole('heading', { name: labels.title, exact: true })).toBeVisible();
  await page.getByRole('button', { name: labels.create, exact: true }).click();
  await page.locator('#cf-admin-user-firstName').fill('Mentor E2E');
  await page.locator('#cf-admin-user-lastName').fill(suffix);
  await page.locator('#cf-admin-user-email').fill(email);
  await page.locator('#cf-admin-user-password').fill(password);
  await page.locator('#cf-admin-user-role').selectOption('MENTOR');
  await page.locator('#cf-admin-user-locale').selectOption('en');

  const createResponse = page.waitForResponse(
    response => new URL(response.url()).pathname === '/api/admin/users' && response.request().method() === 'POST',
  );
  await page.getByRole('button', { name: labels.save, exact: true }).click();
  const response = await createResponse;
  expect(response.status()).toBe(201);
  const created = (await response.json()) as { id: number; role: string; enabled: boolean; email: string };
  const stored = await api<typeof created>(request, admin.token, 'GET', `/api/admin/users/${created.id}`, 200);
  expect(stored).toMatchObject({ role: 'MENTOR', enabled: true, email });
  await expect(page.getByRole('status')).toContainText(labels.saved);
});
