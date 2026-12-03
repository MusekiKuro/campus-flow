import { expect, test } from '@playwright/test';
import { installMockApi } from './mock-api';
import { attachErrorRecorder, checkDesktopAndMobile, maybeCaptureScreenshot, switchLocale } from './qa-helpers';

test.describe('UI-QA HEAD read-only flows (HEAD-01, ANALYTICS-02)', () => {
  test('HeadDashboard, strict sidebar nav, read-only projects & defense sheet, calendar, department & mentor analytics', async ({
    page,
  }) => {
    const errors = attachErrorRecorder(page);
    const api = await installMockApi(page, 'HEAD', 'ru');

    // 1. / (HeadDashboard) & strict sidebar nav
    await page.goto('/');
    await expect(page.locator('#cf-dashboard-heading')).toBeVisible();
    await expect(page.locator('.cf-side-role')).toContainText(/Заведующий|Кафедра/i);

    const desktopNavHrefs = await page.locator('#cf-desktop-nav a').evaluateAll(links => links.map(a => a.getAttribute('href')));
    expect(desktopNavHrefs).toEqual(['/', '/projects', '/calendar', '/admin/analytics', '/notifications']);

    // Ensure NO admin write pages appear in nav or welcome actions
    for (const forbidden of [
      '/admin/users',
      '/admin/invitations',
      '/admin/projects',
      '/admin/teams',
      '/admin/categories',
      '/admin/templates',
    ]) {
      expect(desktopNavHrefs).not.toContain(forbidden);
    }
    await maybeCaptureScreenshot(page, 'uiqa-03-head-dashboard.png');
    await checkDesktopAndMobile(page, 'HEAD / [ru]');

    // 2. /projects (read-only list, no create button)
    await page.goto('/projects');
    await expect(page.getByRole('heading', { level: 1 })).toBeVisible();
    await expect(page.locator('a[href="/projects/new"]')).toHaveCount(0);
    await expect(page.locator('.cf-projects')).toContainText('Интеллектуальный помощник расписания');
    await checkDesktopAndMobile(page, 'HEAD /projects [ru]');

    // 3. /projects/101/overview: NO discussion/files/assistant tabs, NO mutating buttons, defense sheet works
    await page.goto('/projects/101/overview');
    await expect(page.getByRole('heading', { level: 1 })).toContainText('Интеллектуальный помощник расписания');
    const tabHrefs = await page.locator('.cf-project-tabs a').evaluateAll(links => links.map(a => a.getAttribute('href')));
    expect(tabHrefs).toEqual([
      '/projects/101/overview',
      '/projects/101/tasks',
      '/projects/101/milestones',
      '/projects/101/members',
      '/projects/101/evaluation',
    ]);
    expect(tabHrefs.some(h => /\/(discussion|files|assistant)$/.test(h ?? ''))).toBe(false);
    await expect(page.locator('a[href="/projects/101/edit"]')).toHaveCount(0);
    await expect(page.locator('.cf-project-delete')).toHaveCount(0);
    await expect(page.locator('.cf-brief-card')).toHaveCount(0);
    await expect(page.locator('.cf-contribution-panel')).toBeVisible();
    await checkDesktopAndMobile(page, 'HEAD /projects/101/overview [ru]');

    // Direct URL to hidden tab redirects to overview without forbidden API calls
    await page.goto('/projects/101/discussion');
    await expect(page).toHaveURL(/\/projects\/101\/overview$/);

    // Defense sheet link from workspace works
    await page.locator('a[href="/projects/101/defense-sheet"]').click();
    await expect(page).toHaveURL(/\/projects\/101\/defense-sheet$/);
    await expect(page.locator('.cf-defense-sheet')).toBeVisible();
    await checkDesktopAndMobile(page, 'HEAD /projects/101/defense-sheet [ru]');

    // 4. /calendar: HEAD must be able to view department deadlines & download .ics (NOT denied!)
    await page.goto('/calendar');
    await expect(page.getByRole('heading', { level: 1 })).toBeVisible();
    await expect(page.locator('.cf-calendar-grid')).toBeVisible();
    await expect(page.locator('.cf-calendar')).toContainText('Интеллектуальный помощник расписания');
    await page.locator('.cf-calendar-download').click();
    expect(api.downloads.some(u => u.startsWith('/api/calendar/events.ics'))).toBe(true);
    await checkDesktopAndMobile(page, 'HEAD /calendar [ru]');

    // 5. /admin/analytics: read-only notice + department grades CSV + CSV/PDF + link to mentor analytics
    await page.goto('/admin/analytics');
    await expect(page.locator('.cf-admin-readonly')).toBeVisible();
    await page.locator('.cf-admin-readonly button').click();
    expect(api.downloads.some(u => u.startsWith('/api/admin/exports/grades.csv'))).toBe(true);

    await page.locator('.cf-period-exports button').nth(0).click();
    await page.locator('.cf-period-exports button').nth(1).click();
    expect(api.downloads.some(u => u.startsWith('/api/admin/analytics/mentors.csv'))).toBe(true);
    expect(api.downloads.some(u => u.startsWith('/api/admin/analytics/mentors.pdf'))).toBe(true);

    const mentorLink = page.locator('.cf-admin-mentor-links a[href="/head/mentors/3/analytics"]');
    await expect(mentorLink).toBeVisible();
    await checkDesktopAndMobile(page, 'HEAD /admin/analytics [ru]');

    // 6. /head/mentors/3/analytics: opens mentor analytics read-only view
    await mentorLink.click();
    await expect(page).toHaveURL(/\/head\/mentors\/3\/analytics$/);
    await expect(page.locator('.cf-analytics-kpis').first()).toBeVisible();
    await expect(page.locator('.cf-analytics-svg').first()).toBeVisible();
    // Mentor's own grades CSV is MENTOR-only, so HEAD only gets the analytics CSV button (1 button, not 2)
    await expect(page.locator('.cf-analytics-export-btn')).toHaveCount(1);
    await checkDesktopAndMobile(page, 'HEAD /head/mentors/3/analytics [ru]');

    await switchLocale(page, 'kk');
    await checkDesktopAndMobile(page, 'HEAD /head/mentors/3/analytics [kk]');
    await switchLocale(page, 'en');
    await checkDesktopAndMobile(page, 'HEAD /head/mentors/3/analytics [en]');

    api.assertNoUnhandledRequests();
    errors.assertClean();
  });
});
