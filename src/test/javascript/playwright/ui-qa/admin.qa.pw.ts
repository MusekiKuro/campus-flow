import { expect, test } from '@playwright/test';
import { installMockApi } from './mock-api';
import { attachErrorRecorder, checkDesktopAndMobile, maybeCaptureScreenshot, switchLocale } from './qa-helpers';

test.describe('UI-QA ADMIN flows (INVITE-01, HEAD-01, FEAT-07, FEAT-09, ANALYTICS-02)', () => {
  test('invitations with HEAD role, users HEAD filter, analytics periods/sort/exports, project workload hints, milestone templates', async ({
    page,
  }) => {
    const errors = attachErrorRecorder(page);
    const api = await installMockApi(page, 'ADMIN', 'ru');

    // 1. /admin/invitations: list + create invite with HEAD role
    await page.goto('/admin/invitations');
    await expect(page.getByRole('heading', { level: 1 })).toBeVisible();
    await expect(page.locator('table')).toContainText('new.head@campusflow.test');

    const roleSelect = page
      .locator('select')
      .filter({ has: page.locator('option[value="HEAD"]') })
      .first();
    await expect(roleSelect).toBeVisible();
    await roleSelect.selectOption('HEAD');
    await page.locator('input[type="email"]').fill('dean.head@campusflow.test');
    await page.locator('form button[type="submit"]').first().click();

    await expect(page.locator('.cf-admin-editor input[readonly]')).toHaveValue(/\/register\?invite=qa-token-/);
    await expect(page.locator('table')).toContainText('dean.head@campusflow.test');
    await checkDesktopAndMobile(page, 'ADMIN /admin/invitations [ru]');

    // 2. /admin/users: HEAD role filter & badge
    await page.goto('/admin/users');
    await expect(page.getByRole('heading', { level: 1 })).toBeVisible();
    const userRoleFilter = page
      .locator('select')
      .filter({ has: page.locator('option[value="HEAD"]') })
      .first();
    await userRoleFilter.selectOption('HEAD');
    await expect(page.locator('table tbody tr')).toHaveCount(1);
    await expect(page.locator('table tbody')).toContainText('Ерлан Сулейменов');
    await expect(page.locator('table tbody')).toContainText(/Заведующий кафедрой/i);
    await checkDesktopAndMobile(page, 'ADMIN /admin/users [ru]');

    // 3. /admin/analytics: period selector presets + custom range validation + comparison strip + sortable table + exports
    await page.goto('/admin/analytics');
    await expect(page.getByRole('heading', { level: 1 })).toBeVisible();
    await expect(page.locator('table').first()).toContainText('Дамир Касымов');
    await expect(page.locator('table').first()).toContainText('Сауле Жумабаева');

    // Sortable mentor table: toggle sort on first column (name)
    const firstSortHeader = page.locator('table').first().locator('thead th').first();
    await expect(firstSortHeader).toHaveAttribute('aria-sort', 'ascending');
    await firstSortHeader.locator('button').click();
    await expect(firstSortHeader).toHaveAttribute('aria-sort', 'descending');

    // Period selector: preset -> comparison strip appears
    const periodSelect = page.locator('.cf-period select');
    await periodSelect.selectOption('YEAR');
    await expect(page.locator('.cf-period-compare')).toBeVisible();
    await expect(page.locator('.cf-period-compare li')).toHaveCount(4);

    // Custom range validation (from > to shows alert)
    await periodSelect.selectOption('CUSTOM');
    const dateInputs = page.locator('.cf-period input[type="date"]');
    await dateInputs.nth(0).fill('2026-12-01');
    await dateInputs.nth(1).fill('2026-09-01');
    await page.locator('.cf-period-apply').click();
    await expect(page.locator('.cf-period-error[role="alert"]')).toBeVisible();

    // Valid custom range applies cleanly
    await dateInputs.nth(0).fill('2026-09-01');
    await dateInputs.nth(1).fill('2026-12-01');
    await page.locator('.cf-period-apply').click();
    await expect(page.locator('.cf-period-error')).toHaveCount(0);
    await expect(page.locator('.cf-period-compare')).toBeVisible();

    // Category breakdown table visible
    await expect(page.locator('.cf-admin-analytics table')).toHaveCount(2);

    // CSV & PDF export triggers
    const exportButtons = page.locator('.cf-period-exports button');
    await exportButtons.nth(0).click();
    await exportButtons.nth(1).click();
    expect(api.downloads.some(u => u.startsWith('/api/admin/analytics/mentors.csv'))).toBe(true);
    expect(api.downloads.some(u => u.startsWith('/api/admin/analytics/mentors.pdf'))).toBe(true);

    await maybeCaptureScreenshot(page, 'uiqa-02-admin-analytics.png');
    await checkDesktopAndMobile(page, 'ADMIN /admin/analytics [ru]');
    await switchLocale(page, 'kk');
    await checkDesktopAndMobile(page, 'ADMIN /admin/analytics [kk]');
    await switchLocale(page, 'en');
    await checkDesktopAndMobile(page, 'ADMIN /admin/analytics [en]');
    await switchLocale(page, 'ru');

    // 4. /admin/projects: mentor workload hints
    await page.goto('/admin/projects');
    await expect(page.getByRole('heading', { level: 1 })).toBeVisible();
    const mentorOption = page.locator('option', { hasText: 'Дамир Касымов' }).first();
    await expect(mentorOption).toContainText(/активных:\s*3/i);
    await expect(mentorOption).toContainText(/на проверке:\s*1/i);
    await checkDesktopAndMobile(page, 'ADMIN /admin/projects [ru]');

    // 5. /admin/templates: list + create milestone template
    await page.goto('/admin/templates');
    await expect(page.getByRole('heading', { level: 1 })).toBeVisible();
    await expect(page.locator('.cf-admin-templates')).toContainText('Базовый трек AI-проекта');
    await page.locator('.cf-admin-head button.cf-primary').click();
    const form = page.locator('.cf-admin-templates form');
    await expect(form).toBeVisible();
    const textInputs = form.locator('input[type="text"], input:not([type])');
    // Fill required KK/RU/EN template names and stage titles
    const count = await textInputs.count();
    for (let i = 0; i < count; i++) {
      const inp = textInputs.nth(i);
      const val = await inp.inputValue();
      if (!val) await inp.fill(`QA Stage ${i + 1}`);
    }
    await form.locator('button[type="submit"]').click();
    await expect(page.locator('.cf-admin-templates [role="status"]')).toBeVisible();
    await checkDesktopAndMobile(page, 'ADMIN /admin/templates [ru]');

    api.assertNoUnhandledRequests();
    errors.assertClean();
  });
});
