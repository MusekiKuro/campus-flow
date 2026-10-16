import { expect, test } from '@playwright/test';
import { readAdminCredentials, signInUi, signOutUi } from '../../support/campusflow';

test('signs out of the current CampusFlow session', async ({ page }) => {
  await signInUi(page, await readAdminCredentials());
  await signOutUi(page);
  await expect(page.locator('#cf-login-error')).toHaveCount(0);
  await expect(page.locator('header .cf-top-actions a[href="/account/profile"]')).toHaveCount(0);
});
